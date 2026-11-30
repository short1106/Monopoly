package de.aprillerngruppe.kalender;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class ExamTitleTest {

    private static void check(String title, String subject, String topic) {
        CalendarSync.ParsedExam p = CalendarSync.parseExamTitle(title);
        assertNotNull(title, p);
        assertEquals(title, subject, p.subject);
        assertEquals(title, topic, p.title);
    }

    @Test
    public void recognizesTypicalTitles() {
        check("Klausur Mathe", "Mathe", "");
        check("Klausur Mathe: Analysis", "Mathe", "Analysis");
        check("klausur: Deutsch: Erörterung", "Deutsch", "Erörterung");
        check("Matheklausur", "Mathe", "");
        check("Mathe-Klausur: Integrale", "Mathe", "Integrale");
        check("Bio Klausur", "Bio", "");
        check("Klassenarbeit Englisch", "Englisch", "");
        check("Prüfung Physik: Optik", "Physik", "Optik");
        check("[shaqy] klausur mathe: analysis", "Mathe", "analysis");
    }

    @Test
    public void ignoresOtherEvents() {
        assertNull(CalendarSync.parseExamTitle("Zahnarzt"));
        assertNull(CalendarSync.parseExamTitle("[shaqy] lernblock mathe: integrale"));
        assertNull(CalendarSync.parseExamTitle("april lerngruppe: festes treffen"));
        assertNull(CalendarSync.parseExamTitle("Klausur"));
    }

    @Test
    public void readsTags() {
        assertEquals("kimmi", CalendarSync.titleTag("[kimmi] Klausur Bio"));
        assertEquals("", CalendarSync.titleTag("Klausur Bio"));
    }
}
