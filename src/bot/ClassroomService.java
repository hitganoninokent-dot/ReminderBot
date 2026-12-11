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
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ClassroomService {
    private static final DateTimeFormatter LETTER_DATE_FORMAT =
            DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH);

    private record CourseInfo(String id, String name) {
    }

    private record WorkItem(String id, String title, LocalDate dueDate) {
    }

    private record SubmissionInfo(String courseWorkId, String state, Instant updateTime) {
    }

    private record CandidateDeadline(String subject, String taskTitle, LocalDate dueDate) {
    }

    private final HttpClient client;

    public ClassroomService(HttpClient client) {
        this.client = client;
    }

    public String getNextDeadlineAfterNewestTurnedIn(String googleToken, String prefix)
            throws IOException, InterruptedException {
        if (googleToken == null || googleToken.isBlank()) {
            return "Please link your Google Classroom account first on the connect page.";
        }

        HttpRequest coursesReq = HttpRequest.newBuilder()
                .uri(URI.create("https://classroom.googleapis.com/v1/courses?courseStates=ACTIVE&pageSize=20"))
                .header("Authorization", "Bearer " + googleToken)
                .GET()
                .build();

        HttpResponse<String> coursesRes = client.send(coursesReq, HttpResponse.BodyHandlers.ofString());
        if (coursesRes.statusCode() != 200) {
            return "Could not read Google Classroom (HTTP " + coursesRes.statusCode() + "). Relink your Google account.";
        }

        List<CourseInfo> courses = extractCourses(coursesRes.body());
        if (courses.isEmpty()) {
            return "Next deadline: None scheduled.";
        }

        Instant newestTurnedInTime = null;
        LocalDate newestTurnedInDue = null;
        List<CandidateDeadline> undoneDated = new ArrayList<>();

        for (CourseInfo course : courses) {
            if (course.id() == null || course.id().isBlank()) continue;
            String subject = cutText(course.name() == null ? "Course" : course.name(), 28);

            HttpRequest workReq = HttpRequest.newBuilder()
                    .uri(URI.create("https://classroom.googleapis.com/v1/courses/"
                            + URLEncoder.encode(course.id(), StandardCharsets.UTF_8) + "/courseWork?pageSize=20"))
                    .header("Authorization", "Bearer " + googleToken)
                    .GET()
                    .build();

            HttpResponse<String> workRes = client.send(workReq, HttpResponse.BodyHandlers.ofString());
            if (workRes.statusCode() != 200) continue;

            List<WorkItem> items = extractWorkItems(workRes.body());
            if (items.isEmpty()) continue;

            Map<String, WorkItem> workById = new HashMap<>();
            for (WorkItem w : items) {
                if (w.id() != null) workById.put(w.id(), w);
            }

            List<SubmissionInfo> subs = fetchSubmissions(googleToken, course.id());
            Map<String, String> stateByWork = new HashMap<>();

            for (SubmissionInfo sub : subs) {
                if (sub.courseWorkId() != null && sub.state() != null) {
                    stateByWork.put(sub.courseWorkId(), sub.state());
                }
                boolean isDone = "TURNED_IN".equals(sub.state()) || "RETURNED".equals(sub.state());
                if (isDone && sub.updateTime() != null) {
                    if (newestTurnedInTime == null || sub.updateTime().isAfter(newestTurnedInTime)) {
                        newestTurnedInTime = sub.updateTime();
                        WorkItem turnedWork = workById.get(sub.courseWorkId());
                        if (turnedWork != null && turnedWork.dueDate() != null) {
                            newestTurnedInDue = turnedWork.dueDate();
                        }
                    }
                }
            }

            for (WorkItem item : items) {
                if (item.title() == null || item.title().isBlank() || item.dueDate() == null) continue;
                String st = stateByWork.get(item.id());
                if ("TURNED_IN".equals(st) || "RETURNED".equals(st)) continue;
                undoneDated.add(new CandidateDeadline(subject, cutText(item.title(), 44), item.dueDate()));
            }
        }

        if (undoneDated.isEmpty()) {
            return "Next deadline: None scheduled.";
        }

        undoneDated.sort(Comparator.comparing(CandidateDeadline::dueDate));
        CandidateDeadline chosen = null;
        if (newestTurnedInDue != null) {
            for (CandidateDeadline c : undoneDated) {
                if (!c.dueDate().isBefore(newestTurnedInDue)) {
                    chosen = c;
                    break;
                }
            }
        }
        if (chosen == null) {
            chosen = undoneDated.getFirst();
        }

        return prefix + "Next Deadline\n"
                + "Subject: " + chosen.subject() + "\n"
                + "Task: " + chosen.taskTitle() + "\n"
                + "Due: " + chosen.dueDate().format(LETTER_DATE_FORMAT);
    }

    private List<SubmissionInfo> fetchSubmissions(String googleToken, String courseId)
            throws IOException, InterruptedException {
        List<SubmissionInfo> subs = new ArrayList<>();
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("https://classroom.googleapis.com/v1/courses/"
                        + URLEncoder.encode(courseId, StandardCharsets.UTF_8)
                        + "/courseWork/-/studentSubmissions?userId=me&pageSize=50"))
                .header("Authorization", "Bearer " + googleToken)
                .GET()
                .build();

        HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) return subs;

        Matcher m = Pattern.compile("\\{[^{}]*(?:\\{[^{}]*\\}[^{}]*)*\\}").matcher(res.body());
        while (m.find()) {
            String block = m.group();
            String workId = extractJsonString(block, "courseWorkId");
            String state = extractJsonString(block, "state");
            String upd = extractJsonString(block, "updateTime");
            Instant instant = null;
            if (upd != null && !upd.isBlank()) {
                try {
                    instant = Instant.parse(upd);
                } catch (Exception ignored) {
                }
            }
            if (workId != null && state != null) {
                subs.add(new SubmissionInfo(workId, state, instant));
            }
        }
        return subs;
    }

    private static List<CourseInfo> extractCourses(String json) {
        List<CourseInfo> list = new ArrayList<>();
        if (json == null || json.isBlank()) return list;
        Matcher m = Pattern.compile("\\{[^{}]*(?:\\{[^{}]*\\}[^{}]*)*\\}").matcher(json);
        while (m.find()) {
            String block = m.group();
            String id = extractJsonString(block, "id");
            String name = extractJsonString(block, "name");
            if (id != null && name != null) {
                list.add(new CourseInfo(id, name));
            }
        }
        return list;
    }

    private static List<WorkItem> extractWorkItems(String json) {
        List<WorkItem> list = new ArrayList<>();
        if (json == null || json.isBlank()) return list;
        Matcher m = Pattern.compile("\\{[^{}]*(?:\\{[^{}]*\\}[^{}]*)*\\}").matcher(json);
        while (m.find()) {
            String block = m.group();
            String id = extractJsonString(block, "id");
            String title = extractJsonString(block, "title");
            LocalDate due = extractDueDate(block);
            if (title != null) {
                list.add(new WorkItem(id, title, due));
            }
        }
        return list;
    }

    private static LocalDate extractDueDate(String block) {
        Matcher m = Pattern.compile("\"dueDate\"\\s*:\\s*\\{([^}]*)\\}").matcher(block);
        if (!m.find()) return null;
        String dueObj = m.group(1);
        Integer y = extractJsonInt(dueObj, "year");
        Integer mo = extractJsonInt(dueObj, "month");
        Integer d = extractJsonInt(dueObj, "day");
        if (y == null || mo == null || d == null) return null;
        try {
            return LocalDate.of(y, mo, d);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Integer extractJsonInt(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(\\d+)").matcher(json);
        return m.find() ? Integer.parseInt(m.group(1)) : null;
    }

    private static String extractJsonString(String json, String key) {
        if (json == null) return null;
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(json);
        return m.find() ? m.group(1).replace("\\\"", "\"").replace("\\\\", "\\").replace("\\n", "\n") : null;
    }

    private static String cutText(String text, int maxLen) {
        if (text == null) return "";
        String cleaned = text.replaceAll("\\s+", " ").trim();
        return cleaned.length() <= maxLen ? cleaned : cleaned.substring(0, Math.max(1, maxLen - 1)).trim() + "…";
    }
}