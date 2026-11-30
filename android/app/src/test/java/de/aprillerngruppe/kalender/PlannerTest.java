package de.aprillerngruppe.kalender;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PlannerTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);

    @Test
    public void farExamGetsFullBackwardPlan() {
        Planner.Exam exam = new Planner.Exam(1, 1, "Mathe", TODAY.plusDays(21), "Analysis");
        Map<Long, List<String>> topics = new HashMap<>();
        topics.put(1L, Arrays.asList("integrale", "kurvendiskussion"));
        Planner.Result r = Planner.build(Collections.singletonList(exam), topics, TODAY);

        boolean schreibtag = false, lastCheck = false;
        int blocks = 0;
        Planner.Item firstBlock = null;
        for (Planner.Item it : r.items) {
            assertFalse(it.date.isBefore(TODAY));
            assertTrue(it.date.isBefore(exam.date));
            if (it.kind.equals("schreibtag") && it.date.equals(exam.date.minusDays(3))) schreibtag = true;
            if (it.kind.equals("wiederholung") && it.date.equals(exam.date.minusDays(1))) lastCheck = true;
            if (it.kind.equals("lernblock")) {
                blocks++;
                if (firstBlock == null || it.date.isBefore(firstBlock.date)) firstBlock = it;
            }
        }
        assertTrue(schreibtag);
        assertTrue(lastCheck);
        assertEquals(4, blocks);
        assertTrue(firstBlock.title.contains("integrale"));
        assertTrue(r.warnings.isEmpty());
    }

    @Test
    public void tightExamIsCompressed() {
        Planner.Exam exam = new Planner.Exam(1, 1, "Bio", TODAY.plusDays(2), "");
        Planner.Result r = Planner.build(Collections.singletonList(exam), new HashMap<>(), TODAY);
        assertFalse(r.warnings.isEmpty());
        assertTrue(r.items.size() <= 4);
        for (Planner.Item it : r.items) {
            assertTrue(it.date.equals(TODAY) || it.date.equals(TODAY.plusDays(1)));
        }
    }

    @Test
    public void maxTwoPerDayAndNothingOnExamDays() {
        List<Planner.Exam> exams = Arrays.asList(
                new Planner.Exam(1, 1, "Mathe", TODAY.plusDays(10), ""),
                new Planner.Exam(2, 2, "Deutsch", TODAY.plusDays(11), ""),
                new Planner.Exam(3, 3, "Englisch", TODAY.plusDays(12), ""));
        Planner.Result r = Planner.build(exams, new HashMap<>(), TODAY);
        Map<LocalDate, Integer> count = new HashMap<>();
        for (Planner.Item it : r.items) {
            count.merge(it.date, 1, Integer::sum);
            for (Planner.Exam e : exams) assertFalse(it.date.equals(e.date));
        }
        for (int c : count.values()) assertTrue(c <= 2);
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
