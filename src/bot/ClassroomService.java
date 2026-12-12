package bot;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ClassroomService {
    private static final DateTimeFormatter WORD_DATE_FORMAT = DateTimeFormatter.ofPattern("MMMM d, yyyy");
    private final HttpClient httpClient;

    public ClassroomService(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    private record CourseItem(String id, String name) {}

    private record WorkItem(
            String id,
            String title,
            LocalDate dueDate,
            Instant updateTime,
            String state,
            String alternateLink
    ) {}

    public String getNextDeadlineAfterNewestTurnedIn(String accessToken, String prefix)
            throws IOException, InterruptedException {
        String cleanPrefix = prefix == null ? "" : prefix;
        if (accessToken == null || accessToken.isBlank()) {
            return cleanPrefix + "Your Google Classroom account isn't linked yet. Open the setup page and sign in with your school Google account first.";
        }

        List<CourseItem> courses = fetchCourses(accessToken);
        if (courses.isEmpty()) {
            return cleanPrefix + "No active Google Classroom courses were found for your account.";
        }

        LocalDate today = LocalDate.now();
        List<WorkItem> allWork = new ArrayList<>();
        Instant newestTurnedInTime = null;

        for (CourseItem course : courses) {
            List<WorkItem> courseWork = fetchCourseWorkWithSubmissions(accessToken, course.id(), course.name());
            for (WorkItem w : courseWork) {
                allWork.add(w);
                if ("TURNED_IN".equalsIgnoreCase(w.state()) || "RETURNED".equalsIgnoreCase(w.state())) {
                    if (w.updateTime() != null && (newestTurnedInTime == null || w.updateTime().isAfter(newestTurnedInTime))) {
                        newestTurnedInTime = w.updateTime();
                    }
                }
            }
        }

        List<WorkItem> pendingUpcoming = new ArrayList<>();
        for (WorkItem w : allWork) {
            boolean done = "TURNED_IN".equalsIgnoreCase(w.state()) || "RETURNED".equalsIgnoreCase(w.state());
            if (done || w.dueDate() == null) {
                continue;
            }
            if (!w.dueDate().isBefore(today)) {
                pendingUpcoming.add(w);
            }
        }

        if (pendingUpcoming.isEmpty()) {
            return cleanPrefix + "You have no upcoming deadlines after today (" + today.format(WORD_DATE_FORMAT) + ").";
        }

        pendingUpcoming.sort(Comparator.comparing(WorkItem::dueDate));

        WorkItem chosen = pendingUpcoming.get(0);
        if (newestTurnedInTime != null) {
            for (WorkItem w : pendingUpcoming) {
                if (w.updateTime() != null && w.updateTime().isAfter(newestTurnedInTime)) {
                    chosen = w;
                    break;
                }
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append(cleanPrefix).append("Next Deadline:\n")
                .append("• ").append(chosen.title()).append("\n")
                .append("• Due: ").append(chosen.dueDate().format(WORD_DATE_FORMAT));
        if (chosen.alternateLink() != null && !chosen.alternateLink().isBlank()) {
            sb.append("\n• Link: ").append(chosen.alternateLink());
        }
        return sb.toString();
    }

    private List<CourseItem> fetchCourses(String accessToken) throws IOException, InterruptedException {
        List<CourseItem> result = new ArrayList<>();
        String url = "https://classroom.googleapis.com/v1/courses?courseStates=ACTIVE&pageSize=50";
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Authorization", "Bearer " + accessToken)
                .GET()
                .build();
        HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            return result;
        }

        Matcher objMatcher = Pattern.compile("\\{[^{}]*\"id\"\\s*:\\s*\"([^\"]+)\"[^{}]*\\}").matcher(res.body());
        Set<String> seenIds = new HashSet<>();
        while (objMatcher.find()) {
            String block = objMatcher.group();
            String id = extractString(block, "id");
            String name = extractString(block, "name");
            if (id != null && !id.isBlank() && seenIds.add(id)) {
                result.add(new CourseItem(id, name == null ? "Class" : name));
            }
        }
        return result;
    }

    private List<WorkItem> fetchCourseWorkWithSubmissions(String accessToken, String courseId, String courseName)
            throws IOException, InterruptedException {
        List<WorkItem> items = new ArrayList<>();
        String workUrl = "https://classroom.googleapis.com/v1/courses/"
                + URLEncoder.encode(courseId, StandardCharsets.UTF_8)
                + "/courseWork?pageSize=50";

        HttpRequest workReq = HttpRequest.newBuilder()
                .uri(URI.create(workUrl))
                .header("Authorization", "Bearer " + accessToken)
                .GET()
                .build();
        HttpResponse<String> workRes = httpClient.send(workReq, HttpResponse.BodyHandlers.ofString());
        if (workRes.statusCode() < 200 || workRes.statusCode() >= 300) {
            return items;
        }

        Map<String, String> stateByWorkId = fetchSubmissionStates(accessToken, courseId);

        Matcher m = Pattern.compile("\\{[^{}]*\"id\"\\s*:\\s*\"([^\"]+)\"[^{}]*\\}").matcher(workRes.body());
        while (m.find()) {
            String block = m.group();
            String id = extractString(block, "id");
            if (id == null || id.isBlank()) {
                continue;
            }
            String title = extractString(block, "title");
            if (title == null || title.isBlank()) {
                continue;
            }
            LocalDate due = extractDueDate(block);
            Instant updated = extractInstant(block, "updateTime");
            String state = stateByWorkId.getOrDefault(id, "CREATED");
            String link = extractString(block, "alternateLink");

            items.add(new WorkItem(id, courseName + " — " + title, due, updated, state, link));
        }
        return items;
    }

    private Map<String, String> fetchSubmissionStates(String accessToken, String courseId)
            throws IOException, InterruptedException {
        Map<String, String> map = new HashMap<>();
        String subUrl = "https://classroom.googleapis.com/v1/courses/"
                + URLEncoder.encode(courseId, StandardCharsets.UTF_8)
                + "/courseWork/-/studentSubmissions?pageSize=100";

        HttpRequest subReq = HttpRequest.newBuilder()
                .uri(URI.create(subUrl))
                .header("Authorization", "Bearer " + accessToken)
                .GET()
                .build();
        HttpResponse<String> subRes = httpClient.send(subReq, HttpResponse.BodyHandlers.ofString());
        if (subRes.statusCode() < 200 || subRes.statusCode() >= 300) {
            return map;
        }

        Matcher m = Pattern.compile("\\{[^{}]*\"courseWorkId\"\\s*:\\s*\"([^\"]+)\"[^{}]*\\}").matcher(subRes.body());
        while (m.find()) {
            String block = m.group();
            String cwId = extractString(block, "courseWorkId");
            String state = extractString(block, "state");
            if (cwId != null && state != null) {
                map.put(cwId, state);
            }
        }
        return map;
    }

    private static LocalDate extractDueDate(String json) {
        Matcher ym = Pattern.compile("\"dueDate\"\\s*:\\s*\\{([^}]*)\\}").matcher(json);
        if (!ym.find()) {
            return null;
        }
        String body = ym.group(1);
        Integer year = extractInt(body, "year");
        Integer month = extractInt(body, "month");
        Integer day = extractInt(body, "day");
        if (year == null || month == null || day == null || year <= 0 || month <= 0 || day <= 0) {
            return null;
        }
        try {
            return LocalDate.of(year, month, day);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Instant extractInstant(String json, String key) {
        String val = extractString(json, key);
        if (val == null || val.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(val);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Integer extractInt(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(\\d+)").matcher(json);
        if (!m.find()) {
            return null;
        }
        try {
            return Integer.parseInt(m.group(1));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String extractString(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(json);
        if (!m.find()) {
            return null;
        }
        return m.group(1)
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
                .replace("\\n", "\n");
    }
}