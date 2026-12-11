package bot;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Talks to the Google Classroom API as the student and builds the reminder message.
 *
 * Rule used: find the assignment the student turned in most recently, then show the
 * next upcoming deadline that is due after it. If there is none after it, show the
 * soonest upcoming deadline that is not turned in yet.
 */
public class ClassroomService {
    private static final String API = "https://classroom.googleapis.com/v1";
    private static final DateTimeFormatter DUE_FORMAT =
            DateTimeFormatter.ofPattern("EEE, MMM d 'at' h:mm a", Locale.ENGLISH);

    private final HttpClient http;
    private final ZoneId zone;

    public ClassroomService(HttpClient http, ZoneId zone) {
        this.http = http;
        this.zone = zone;
    }

    /** One assignment with its due time and the student's submission state. */
    private record Item(String title, String course, Instant due, String state, Instant updated) {
        boolean turnedIn() {
            return "TURNED_IN".equals(state) || "RETURNED".equals(state);
        }
    }

    private static class AuthException extends IOException {
        AuthException(String message) {
            super(message);
        }
    }

    public String getNextDeadlineAfterNewestTurnedIn(String token, String prefix)
            throws IOException, InterruptedException {
        if (token == null || token.isBlank()) {
            return prefix + "I can't see your Google Classroom yet. Message \"login\" to connect your school Google account.";
        }
        try {
            List<Item> items = loadItems(token);
            Instant now = Instant.now();

            Item newestTurnedIn = items.stream()
                    .filter(Item::turnedIn)
                    .filter(i -> i.updated() != null)
                    .max(Comparator.comparing(Item::updated))
                    .orElse(null);

            List<Item> upcoming = new ArrayList<>();
            for (Item i : items) {
                if (!i.turnedIn() && i.due() != null && !i.due().isBefore(now)) upcoming.add(i);
            }
            upcoming.sort(Comparator.comparing(Item::due));

            Item next = null;
            if (newestTurnedIn != null && newestTurnedIn.due() != null) {
                for (Item i : upcoming) {
                    if (i.due().isAfter(newestTurnedIn.due())) {
                        next = i;
                        break;
                    }
                }
            }
            if (next == null && !upcoming.isEmpty()) next = upcoming.get(0);

            if (next == null) {
                return prefix + "No upcoming deadlines in Google Classroom right now. Nice work!";
            }

            StringBuilder sb = new StringBuilder(prefix);
            sb.append("Next deadline: ").append(next.title()).append('\n');
            sb.append("Course: ").append(next.course()).append('\n');
            sb.append("Due: ").append(formatDue(next.due())).append(" (").append(relative(now, next.due())).append(')');
            if (newestTurnedIn != null) {
                sb.append("\n\nLast turned in: ").append(newestTurnedIn.title())
                        .append(" (").append(newestTurnedIn.course()).append(')');
            }
            return sb.toString();
        } catch (AuthException e) {
            System.err.println("[Classroom] Auth problem: " + e.getMessage());
            return prefix + "Google Classroom no longer lets me in. Message \"login\" and connect your school Google account again.";
        } catch (InterruptedException e) {
            throw e;
        } catch (IOException e) {
            System.err.println("[Classroom] Error: " + e.getMessage());
            return prefix + "I couldn't reach Google Classroom just now. Try again in a minute.";
        }
    }

    // ---------- Loading data ----------

    private List<Item> loadItems(String token) throws IOException, InterruptedException {
        List<Item> result = new ArrayList<>();

        List<Map<String, Object>> courses =
                listAll(token, API + "/courses?studentId=me&courseStates=ACTIVE&pageSize=100", "courses");

        for (Map<String, Object> course : courses) {
            String courseId = Json.str(course, "id");
            if (courseId == null) continue;
            String courseName = Json.str(course, "name");
            if (courseName == null) courseName = "Course";

            Map<String, Object[]> workById = new HashMap<>(); // id -> {title, due}
            for (Map<String, Object> w : listAll(token,
                    API + "/courses/" + enc(courseId) + "/courseWork?pageSize=100", "courseWork")) {
                String id = Json.str(w, "id");
                if (id == null) continue;
                String title = Json.str(w, "title");
                workById.put(id, new Object[]{title == null ? "Untitled" : title, parseDue(w)});
            }

            for (Map<String, Object> sub : listAll(token,
                    API + "/courses/" + enc(courseId) + "/courseWork/-/studentSubmissions?userId=me&pageSize=100",
                    "studentSubmissions")) {
                Object[] work = workById.get(Json.str(sub, "courseWorkId"));
                if (work == null) continue;
                String state = Json.str(sub, "state");
                Instant updated = parseInstant(Json.str(sub, "updateTime"));
                result.add(new Item((String) work[0], courseName, (Instant) work[1], state, updated));
            }
        }
        return result;
    }

    private List<Map<String, Object>> listAll(String token, String baseUrl, String listKey)
            throws IOException, InterruptedException {
        List<Map<String, Object>> all = new ArrayList<>();
        String pageToken = null;
        int pages = 0;
        do {
            String url = baseUrl + (pageToken == null ? "" : "&pageToken=" + enc(pageToken));
            Map<String, Object> page = get(token, url);
            for (Object o : Json.asList(page.get(listKey))) all.add(Json.asObject(o));
            pageToken = Json.str(page, "nextPageToken");
        } while (pageToken != null && !pageToken.isBlank() && ++pages < 20);
        return all;
    }

    private Map<String, Object> get(String token, String url) throws IOException, InterruptedException {
        HttpResponse<String> res = http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .header("Authorization", "Bearer " + token)
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        int code = res.statusCode();
        if (code == 401 || code == 403) {
            throw new AuthException("HTTP " + code + ": " + shorten(res.body()));
        }
        if (code < 200 || code >= 300) {
            throw new IOException("HTTP " + code + ": " + shorten(res.body()));
        }
        return Json.parseObject(res.body());
    }

    // ---------- Dates ----------

    /** Classroom sends due date and time in UTC. A date with no time means end of day (local time). */
    private Instant parseDue(Map<String, Object> work) {
        Map<String, Object> d = Json.asObject(work.get("dueDate"));
        if (!d.containsKey("year") || !d.containsKey("month") || !d.containsKey("day")) return null;
        try {
            LocalDate date = LocalDate.of(
                    (int) Json.num(d, "year", 0), (int) Json.num(d, "month", 1), (int) Json.num(d, "day", 1));
            Object timeObj = work.get("dueTime");
            if (timeObj == null) {
                return ZonedDateTime.of(LocalDateTime.of(date, LocalTime.of(23, 59)), zone).toInstant();
            }
            Map<String, Object> t = Json.asObject(timeObj);
            LocalTime time = LocalTime.of((int) Json.num(t, "hours", 0), (int) Json.num(t, "minutes", 0));
            return LocalDateTime.of(date, time).toInstant(ZoneOffset.UTC);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Instant parseInstant(String s) {
        if (s == null) return null;
        try {
            return Instant.parse(s);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String formatDue(Instant due) {
        return due.atZone(zone).format(DUE_FORMAT);
    }

    private static String relative(Instant now, Instant due) {
        Duration d = Duration.between(now, due);
        long days = d.toDays();
        if (days >= 2) return "in " + days + " days";
        if (days == 1) return "tomorrow";
        long hours = d.toHours();
        if (hours >= 1) return "in " + hours + (hours == 1 ? " hour" : " hours");
        long minutes = Math.max(1, d.toMinutes());
        return "in " + minutes + (minutes == 1 ? " minute" : " minutes");
    }

    // ---------- Small helpers ----------

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String shorten(String s) {
        if (s == null) return "";
        String one = s.replace('\n', ' ').trim();
        return one.length() > 300 ? one.substring(0, 300) + "…" : one;
    }
}