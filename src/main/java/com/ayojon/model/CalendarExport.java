package com.ayojon.model;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * F13 (Nora): writes events as the text of a calendar file. It only builds text and uses no database.
 *
 * .ics is the format of Google Calendar, Apple Calendar and Outlook. Its rules are in RFC 5545.
 * .csv is a table. The column names are the ones Google Calendar can import.
 */
public final class CalendarExport {

    public static final String TIME_ZONE = "Asia/Dhaka";
    static final String PRODID = "-//Ayojon//Event Calendar//EN";
    static final int MAX_LINE_BYTES = 75;

    private static final DateTimeFormatter ICS_LOCAL = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss", Locale.ROOT);
    private static final DateTimeFormatter ICS_UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT);
    private static final DateTimeFormatter CSV_DATE = DateTimeFormatter.ofPattern("MM/dd/yyyy", Locale.US);
    private static final DateTimeFormatter CSV_TIME = DateTimeFormatter.ofPattern("hh:mm a", Locale.US);

    private CalendarExport() {}

    // ==================== .ics ====================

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
        LocalDateTime end = endOf(event);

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

    // ==================== .csv ====================

    public static String toCsv(List<CalendarEvent> events) {
        StringBuilder out = new StringBuilder();
        out.append("Subject,Start Date,Start Time,End Date,End Time,All Day Event,Description,Location,Private\r\n");
        for (CalendarEvent event : events) {
            LocalDateTime start = event.startTime();
            LocalDateTime end = endOf(event);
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

    // ==================== Shared text ====================

    /** Calendar apps reject an event that ends before it starts, so such an event gets one hour. */
    private static LocalDateTime endOf(CalendarEvent event) {
        LocalDateTime end = event.endTime();
        if (end == null || !end.isAfter(event.startTime())) {
            return event.startTime().plusHours(1);
        }
        return end;
    }

    /** The description text, the same in both formats. */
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
        if (name.isEmpty()) {
            return address;
        }
        if (address.isEmpty() || address.equalsIgnoreCase(name)) {
            return name;
        }
        return name + ", " + address;
    }

    static String priceText(BigDecimal price) {
        if (price == null || price.signum() == 0) {
            return "Free";
        }
        return "BDT " + price.stripTrailingZeros().toPlainString();
    }

    /** Organizers type the ticket link, so only a real http(s) link without spaces is used. Else null. */
    static String safeUrl(String text) {
        if (text == null) {
            return null;
        }
        String url = text.trim();
        boolean looksValid = url.length() <= 500 && url.matches("(?i)https?://[^\\s\\p{Cntrl}]+");
        if (!looksValid) {
            return null;
        }
        try {
            return new URI(url).getHost() == null ? null : url;
        } catch (URISyntaxException error) {
            return null;
        }
    }

    // ==================== Special characters and long lines ====================

    /** In .ics text, a backslash, ; , and a line break have a meaning, so they get a backslash in front. */
    static String escapeText(String text) {
        if (text == null) {
            return "";
        }
        return text
                .replace("\\", "\\\\") // must be first, or it would change the lines below
                .replace(";", "\\;")
                .replace(",", "\\,")
                .replace("\r\n", "\n")
                .replace("\r", "\n")
                .replace("\n", "\\n")
                .replaceAll("[\\p{Cntrl}&&[^\t]]", ""); // remove other invisible characters
    }

    /**
     * An .ics line may be at most 75 bytes long. A longer line continues on the next line,
     * which starts with a space. A Bangla letter needs 3 bytes and is never cut in half.
     */
    static String fold(String line) {
        StringBuilder result = new StringBuilder();
        int bytesInLine = 0;

        for (int codePoint : line.codePoints().toArray()) {
            String character = Character.toString(codePoint);
            int size = character.getBytes(StandardCharsets.UTF_8).length;
            if (bytesInLine + size > MAX_LINE_BYTES) {
                result.append("\r\n ");
                bytesInLine = 1; // the space at the start counts too
            }
            result.append(character);
            bytesInLine += size;
        }
        return result.toString();
    }

    /**
     * One table cell. Two special cases:
     * a cell starting with = + - or @ could run as a formula in Excel, so it gets a ' in front;
     * a cell with a comma, quote or line break must be inside quotes.
     */
    static String csvCell(String value) {
        String text = value == null ? "" : value;
        if (text.matches("(?s)[=+\\-@\t\r].*")) {
            text = "'" + text;
        }
        if (text.matches("(?s).*[,\"\n\r].*")) {
            text = "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }
}
