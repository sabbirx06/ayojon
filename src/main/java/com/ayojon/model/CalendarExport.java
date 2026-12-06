package com.ayojon.model;

import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * F2: turns events into calendar files. No database and no framework here, only text formatting,
 * so the rules below can be tested directly.
 *
 * .ics follows RFC 5545: CRLF line ends, lines folded at 75 octets, and ; , \ and line breaks
 * escaped in text values. Event times are written as Asia/Dhaka local times with a VTIMEZONE block.
 * Bangladesh is a fixed UTC+6 (no daylight saving), so one STANDARD rule is enough.
 *
 * .csv uses the columns Google Calendar's own CSV import expects (Subject, Start Date, Start Time,
 * End Date, End Time, All Day Event, Description, Location, Private), with US-style dates and times.
 * Cells that a spreadsheet could read as a formula are neutralised (CSV injection).
 */
public final class CalendarExport {
    public static final String TIME_ZONE = "Asia/Dhaka";
    static final String PRODID = "-//Ayojon//Event Calendar//EN";
    static final int FOLD_OCTETS = 75;

    private static final DateTimeFormatter ICS_LOCAL = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss", Locale.ROOT);
    private static final DateTimeFormatter ICS_UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT);
    private static final DateTimeFormatter CSV_DATE = DateTimeFormatter.ofPattern("MM/dd/yyyy", Locale.US);
    private static final DateTimeFormatter CSV_TIME = DateTimeFormatter.ofPattern("hh:mm a", Locale.US);

    private CalendarExport() {}

    // ---------------------------------------------------------------- .ics

    public static String toIcs(List<CalendarEvent> events, String calendarName, Instant now) {
        List<String> lines = new ArrayList<>();
        lines.add("BEGIN:VCALENDAR");
        lines.add("VERSION:2.0");
        lines.add("PRODID:" + PRODID);
        lines.add("CALSCALE:GREGORIAN");
        lines.add("METHOD:PUBLISH");
        lines.add("X-WR-CALNAME:" + escapeText(calendarName));
        lines.add("X-WR-TIMEZONE:" + TIME_ZONE);
        lines.add("BEGIN:VTIMEZONE");
        lines.add("TZID:" + TIME_ZONE);
        lines.add("BEGIN:STANDARD");
        lines.add("DTSTART:19700101T000000");
        lines.add("TZOFFSETFROM:+0600");
        lines.add("TZOFFSETTO:+0600");
        lines.add("TZNAME:BST");
        lines.add("END:STANDARD");
        lines.add("END:VTIMEZONE");
        String stamp = ICS_UTC.format(now.atOffset(ZoneOffset.UTC));
        for (CalendarEvent event : events) {
            addEvent(lines, event, stamp);
        }
        lines.add("END:VCALENDAR");

        StringBuilder out = new StringBuilder();
        for (String line : lines) {
            out.append(fold(line)).append("\r\n");
        }
        return out.toString();
    }

    private static void addEvent(List<String> lines, CalendarEvent event, String stamp) {
        LocalDateTime start = event.startTime();
        LocalDateTime end = event.endTime();
        if (end == null || !end.isAfter(start)) {
            end = start.plusHours(1); // a calendar app rejects an event that ends before it starts
        }
        lines.add("BEGIN:VEVENT");
        lines.add("UID:event-" + event.id() + "@ayojon");
        lines.add("DTSTAMP:" + stamp);
        lines.add("SEQUENCE:" + Math.max(0, event.revision()));
        lines.add("DTSTART;TZID=" + TIME_ZONE + ":" + ICS_LOCAL.format(start));
        lines.add("DTEND;TZID=" + TIME_ZONE + ":" + ICS_LOCAL.format(end));
        lines.add("SUMMARY:" + escapeText(event.title()));
        String description = String.join("\n", descriptionLines(event));
        if (!description.isBlank()) {
            lines.add("DESCRIPTION:" + escapeText(description));
        }
        String location = location(event);
        if (!location.isEmpty()) {
            lines.add("LOCATION:" + escapeText(location));
        }
        if (event.latitude() != null && event.longitude() != null) {
            // GEO is two numbers split by a literal semicolon, so it is not escaped as text.
            lines.add(String.format(Locale.ROOT, "GEO:%.6f;%.6f", event.latitude(), event.longitude()));
        }
        if (event.category() != null && !event.category().isBlank()) {
            lines.add("CATEGORIES:" + escapeText(event.category()));
        }
        String url = safeUrl(event.ticketUrl());
        if (url != null) {
            lines.add("URL:" + url);
        }
        lines.add("STATUS:CONFIRMED");
        lines.add("TRANSP:OPAQUE");
        lines.add("END:VEVENT");
    }

    // ---------------------------------------------------------------- .csv

    public static String toCsv(List<CalendarEvent> events) {
        StringBuilder out = new StringBuilder();
        out.append("Subject,Start Date,Start Time,End Date,End Time,All Day Event,Description,Location,Private\r\n");
        for (CalendarEvent event : events) {
            LocalDateTime start = event.startTime();
            LocalDateTime end = event.endTime();
            if (end == null || !end.isAfter(start)) {
                end = start.plusHours(1);
            }
            out.append(csvCell(event.title())).append(',')
                    .append(CSV_DATE.format(start)).append(',')
                    .append(CSV_TIME.format(start)).append(',')
                    .append(CSV_DATE.format(end)).append(',')
                    .append(CSV_TIME.format(end)).append(',')
                    .append("False").append(',')
                    .append(csvCell(String.join("\n", descriptionLines(event)))).append(',')
                    .append(csvCell(location(event))).append(',')
                    .append("False\r\n");
        }
        return out.toString();
    }

    // ---------------------------------------------------------------- shared text

    /** The same human-readable details go into both formats. */
    static List<String> descriptionLines(CalendarEvent event) {
        List<String> lines = new ArrayList<>();
        if (event.description() != null && !event.description().isBlank()) {
            lines.add(event.description().trim());
            lines.add("");
        }
        if (event.category() != null && !event.category().isBlank()) {
            lines.add("Category: " + event.category());
        }
        lines.add("Entry: " + priceText(event.price()));
        String url = safeUrl(event.ticketUrl());
        if (url != null) {
            lines.add("Tickets: " + url);
        }
        return lines;
    }

    static String location(CalendarEvent event) {
        String name = event.venueName() == null ? "" : event.venueName().trim();
        String address = event.venueAddress() == null ? "" : event.venueAddress().trim();
        if (name.isEmpty()) return address;
        if (address.isEmpty() || address.equalsIgnoreCase(name)) return name;
        return name + ", " + address;
    }

    static String priceText(BigDecimal price) {
        if (price == null || price.signum() == 0) return "Free";
        return "BDT " + price.stripTrailingZeros().toPlainString();
    }

    /** Organizers type ticket links, so only plain http(s) links without spaces or line breaks are written. */
    static String safeUrl(String raw) {
        if (raw == null) return null;
        String url = raw.trim();
        if (url.isEmpty() || url.length() > 500 || url.chars().anyMatch(c -> c <= 0x20 || c == 0x7f)) return null;
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) return null;
            return uri.getHost() == null ? null : url;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- escaping and folding

    /** RFC 5545 section 3.3.11 TEXT: escape backslash, semicolon, comma and line breaks; drop other control characters. */
    static String escapeText(String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\' -> out.append("\\\\");
                case ';' -> out.append("\\;");
                case ',' -> out.append("\\,");
                case '\r' -> {
                    out.append("\\n");
                    if (i + 1 < value.length() && value.charAt(i + 1) == '\n') i++; // CRLF is one break
                }
                case '\n' -> out.append("\\n");
                default -> {
                    if (c >= 0x20 && c != 0x7f || c == '\t') out.append(c);
                }
            }
        }
        return out.toString();
    }

    /**
     * Folds a content line so no line is longer than 75 octets (UTF-8), as RFC 5545 section 3.1 requires.
     * Each continuation line starts with one space. A multi-byte character (for example Bangla) is never split.
     */
    static String fold(String line) {
        if (line.getBytes(StandardCharsets.UTF_8).length <= FOLD_OCTETS) return line;
        StringBuilder out = new StringBuilder();
        int octets = 0;
        int limit = FOLD_OCTETS;
        for (int i = 0; i < line.length(); ) {
            int cp = line.codePointAt(i);
            int size = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
            if (octets + size > limit) {
                out.append("\r\n ");
                octets = 1;          // the leading space counts toward the 75
                limit = FOLD_OCTETS;
            }
            out.appendCodePoint(cp);
            octets += size;
            i += Character.charCount(cp);
        }
        return out.toString();
    }

    /** RFC 4180 quoting, plus a leading apostrophe on cells a spreadsheet could run as a formula. */
    static String csvCell(String value) {
        String text = value == null ? "" : value;
        if (!text.isEmpty()) {
            char first = text.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                text = "'" + text;
            }
        }
        if (text.indexOf(',') >= 0 || text.indexOf('"') >= 0 || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }
}
