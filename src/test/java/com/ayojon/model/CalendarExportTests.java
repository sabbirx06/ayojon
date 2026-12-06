package com.ayojon.model;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** F2 (Nora): the .ics and CSV text. No database or Spring needed. */
class CalendarExportTests {
    static final Instant NOW = Instant.parse("2026-12-06T03:48:00Z");

    static CalendarEvent jazz() {
        return new CalendarEvent(12, "Jazz Night, Live; \"Dhaka\"", "Line one\nLine two\\end", "Music",
                "Army Stadium", "Dhaka Cantonment, Dhaka",
                LocalDateTime.of(2026, 11, 20, 15, 0), LocalDateTime.of(2026, 11, 20, 18, 30),
                new BigDecimal("1200.00"), "https://tickets.example.com/jazz?a=1&b=2", 23.8103, 90.4125, 3);
    }

    static CalendarEvent banglaWithBadData() {
        return new CalendarEvent(13, "=HYPERLINK(\"http://evil\")", "বাংলা উৎসব ".repeat(30), "Culture",
                "মাঠ", "ঢাকা", LocalDateTime.of(2026, 12, 1, 20, 0), LocalDateTime.of(2026, 12, 1, 19, 0),
                BigDecimal.ZERO, "javascript:alert(1)", null, null, 0);
    }

    @Test
    void icsIsAWellFormedCalendarWithCrlfLinesAndADhakaTimeZone() {
        String ics = CalendarExport.toIcs(List.of(jazz()), "Ayojon saved events", NOW);

        assertTrue(ics.startsWith("BEGIN:VCALENDAR\r\n"));
        assertTrue(ics.endsWith("END:VCALENDAR\r\n"));
        assertFalse(ics.replace("\r\n", "").contains("\n"), "only CRLF line breaks");
        assertTrue(ics.contains("VERSION:2.0\r\n"));
        assertTrue(ics.contains("TZID:Asia/Dhaka\r\n"));
        assertTrue(ics.contains("TZOFFSETTO:+0600\r\n"));
        assertTrue(ics.contains("DTSTAMP:20261206T034800Z\r\n"));
        assertTrue(ics.contains("DTSTART;TZID=Asia/Dhaka:20261120T150000\r\n"));
        assertTrue(ics.contains("DTEND;TZID=Asia/Dhaka:20261120T183000\r\n"));
    }

    @Test
    void eventFieldsAreEscapedAndCarryAStableIdAndRevision() {
        String ics = CalendarExport.toIcs(List.of(jazz()), "Ayojon saved events", NOW).replace("\r\n ", "");

        assertTrue(ics.contains("UID:event-12@ayojon\r\n"));
        assertTrue(ics.contains("SEQUENCE:3\r\n"));
        assertTrue(ics.contains("SUMMARY:Jazz Night\\, Live\\; \"Dhaka\"\r\n"));
        assertTrue(ics.contains("LOCATION:Army Stadium\\, Dhaka Cantonment\\, Dhaka\r\n"));
        assertTrue(ics.contains("GEO:23.810300;90.412500\r\n"));
        assertTrue(ics.contains("URL:https://tickets.example.com/jazz?a=1&b=2\r\n"));
        assertTrue(ics.contains("DESCRIPTION:Line one\\nLine two\\\\end\\n\\nCategory: Music\\nEntry: BDT 1200\\nTickets: "
                + "https://tickets.example.com/jazz?a=1&b=2\r\n"));
    }

    @Test
    void linesAreFoldedAtSeventyFiveOctetsWithoutSplittingBangla() {
        String ics = CalendarExport.toIcs(List.of(banglaWithBadData()), "x", NOW);

        for (String line : ics.split("\r\n")) {
            assertTrue(line.getBytes(StandardCharsets.UTF_8).length <= 75, "too long: " + line);
        }
        String unfolded = ics.replace("\r\n ", "");
        assertTrue(unfolded.contains("বাংলা উৎসব বাংলা উৎসব"));
        assertFalse(unfolded.contains("�"));
    }

    @Test
    void unsafeLinksAreDroppedAndAnEndBeforeTheStartBecomesOneHour() {
        String ics = CalendarExport.toIcs(List.of(banglaWithBadData()), "x", NOW);

        assertFalse(ics.contains("javascript:"));
        assertFalse(ics.contains("URL:"));
        assertFalse(ics.contains("GEO:"));
        assertTrue(ics.contains("DTSTART;TZID=Asia/Dhaka:20261201T200000\r\n"));
        assertTrue(ics.contains("DTEND;TZID=Asia/Dhaka:20261201T210000\r\n"));
    }

    @Test
    void csvUsesGoogleCalendarColumnsWithQuotingAndUsDatesAndTimes() {
        String csv = CalendarExport.toCsv(List.of(jazz()));

        assertTrue(csv.startsWith(
                "Subject,Start Date,Start Time,End Date,End Time,All Day Event,Description,Location,Private\r\n"));
        assertTrue(csv.contains("\"Jazz Night, Live; \"\"Dhaka\"\"\",11/20/2026,03:00 PM,11/20/2026,06:30 PM,False,"));
        assertTrue(csv.contains("\"Army Stadium, Dhaka Cantonment, Dhaka\",False\r\n"));
        assertTrue(csv.contains("Entry: BDT 1200"));
    }

    @Test
    void csvNeutralisesFormulasAndFixesAnEndBeforeTheStart() {
        String csv = CalendarExport.toCsv(List.of(banglaWithBadData()));

        assertTrue(csv.contains("\"'=HYPERLINK(\"\"http://evil\"\")\""), "formula cell gets a leading apostrophe");
        assertTrue(csv.contains("12/01/2026,08:00 PM,12/01/2026,09:00 PM"));
        assertFalse(csv.contains("javascript:"));
    }

    @Test
    void anEmptyListStillGivesAValidFile() {
        assertTrue(CalendarExport.toIcs(List.of(), "x", NOW).contains("BEGIN:VTIMEZONE"));
        assertEquals("Subject,Start Date,Start Time,End Date,End Time,All Day Event,Description,Location,Private\r\n",
                CalendarExport.toCsv(List.of()));
    }
}
