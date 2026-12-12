package bot;

import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.OutputStream;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Handles the /api/* endpoints used by the dashboard. */
final class DashboardApi {
    private DashboardApi() {}

    static void handle(HttpExchange exchange, String key, StudyStore studyStore,
                       LinkStore linkStore, ClassroomService classroomService, HttpClient httpClient, ZoneId zone) {
        try {
            String path = exchange.getRequestURI().getPath();
            if ("GET".equalsIgnoreCase(exchange.getRequestMethod()) && "/api/state".equals(path)) {
                Map<String, Object> state = stateMap(key, studyStore, zone);
                sendText(exchange, 200, "application/json; charset=UTF-8", Json.stringify(state));
            } else if ("POST".equalsIgnoreCase(exchange.getRequestMethod()) && "/api/task".equals(path)) {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Map<String, String> q = Main.parseQuery(body);
                String text = q.get("text");
                if (text == null || text.isBlank()) {
                    sendText(exchange, 400, "text/plain; charset=UTF-8", "missing text");
                    return;
                }
                studyStore.addTask(key, text);
                sendText(exchange, 200, "text/plain; charset=UTF-8", "ok");
            } else if ("POST".equalsIgnoreCase(exchange.getRequestMethod()) && "/api/task/toggle".equals(path)) {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Map<String, String> q = Main.parseQuery(body);
                String id = q.get("id");
                if (id == null || id.isBlank()) {
                    sendText(exchange, 400, "text/plain; charset=UTF-8", "missing id");
                    return;
                }
                studyStore.toggleTask(key, id);
                sendText(exchange, 200, "text/plain; charset=UTF-8", "ok");
            } else if ("POST".equalsIgnoreCase(exchange.getRequestMethod()) && "/api/task/delete".equals(path)) {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Map<String, String> q = Main.parseQuery(body);
                String id = q.get("id");
                if (id == null || id.isBlank()) {
                    sendText(exchange, 400, "text/plain; charset=UTF-8", "missing id");
                    return;
                }
                studyStore.deleteTask(key, id);
                sendText(exchange, 200, "text/plain; charset=UTF-8", "ok");
            } else if ("POST".equalsIgnoreCase(exchange.getRequestMethod()) && "/api/note".equals(path)) {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Map<String, String> q = Main.parseQuery(body);
                String text = q.get("text");
                if (text == null || text.isBlank()) {
                    sendText(exchange, 400, "text/plain; charset=UTF-8", "missing text");
                    return;
                }
                studyStore.addNote(key, text);
                sendText(exchange, 200, "text/plain; charset=UTF-8", "ok");
            } else if ("POST".equalsIgnoreCase(exchange.getRequestMethod()) && "/api/note/delete".equals(path)) {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Map<String, String> q = Main.parseQuery(body);
                String id = q.get("id");
                if (id == null || id.isBlank()) {
                    sendText(exchange, 400, "text/plain; charset=UTF-8", "missing id");
                    return;
                }
                studyStore.deleteNote(key, id);
                sendText(exchange, 200, "text/plain; charset=UTF-8", "ok");
            } else if ("GET".equalsIgnoreCase(exchange.getRequestMethod()) && "/api/welcome".equals(path)) {
                sendText(exchange, 200, "text/plain; charset=UTF-8", welcomeText(key, studyStore));
            } else if ("POST".equalsIgnoreCase(exchange.getRequestMethod()) && "/api/chat".equals(path)) {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Map<String, String> q = Main.parseQuery(body);
                String message = q.get("message");
                if (message == null) {
                    sendText(exchange, 400, "text/plain; charset=UTF-8", "missing message");
                    return;
                }
                sendText(exchange, 200, "text/plain; charset=UTF-8", chatReply(message, key, studyStore, linkStore,
                        classroomService, httpClient, zone));
            } else if ("GET".equalsIgnoreCase(exchange.getRequestMethod()) && "/api/deadline".equals(path)) {
                sendText(exchange, 200, "text/plain; charset=UTF-8", deadlineText(key, linkStore, classroomService, httpClient));
            } else if ("POST".equalsIgnoreCase(exchange.getRequestMethod()) && "/api/focus".equals(path)) {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Map<String, String> q = Main.parseQuery(body);
                String minutes = q.get("minutes");
                if (minutes == null) {
                    sendText(exchange, 400, "text/plain; charset=UTF-8", "missing minutes");
                    return;
                }
                try {
                    int m = Integer.parseInt(minutes.trim());
                    studyStore.addFocus(key, m, LocalDate.now(zone));
                    sendText(exchange, 200, "text/plain; charset=UTF-8", "ok");
                } catch (NumberFormatException e) {
                    sendText(exchange, 400, "text/plain; charset=UTF-8", "bad minutes");
                }
            } else {
                sendText(exchange, 404, "text/plain; charset=UTF-8", "not found");
            }
        } catch (Exception e) {
            try {
                sendText(exchange, 500, "text/plain; charset=UTF-8", "Error: " + e.getMessage());
            } catch (IOException ignored) {}
        }
    }

    private static Map<String, Object> stateMap(String key, StudyStore studyStore, ZoneId zone) {
        List<Object> tasks = new ArrayList<>();
        for (StudyStore.Item t : studyStore.tasks(key)) tasks.add(itemMap(t));
        List<Object> notes = new ArrayList<>();
        for (StudyStore.Item n : studyStore.notes(key)) notes.add(itemMap(n));
        Map<String, Object> stats = new LinkedHashMap<>();
        LocalDate today = LocalDate.now(zone);
        stats.put("today", studyStore.focusToday(key, today));
        stats.put("total", studyStore.focusTotal(key));
        stats.put("streak", studyStore.streak(key, today));
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("tasks", tasks);
        root.put("notes", notes);
        root.put("stats", stats);
        return root;
    }

    private static Map<String, Object> itemMap(StudyStore.Item item) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", item.id);
        m.put("text", item.text);
        m.put("done", item.done);
        return m;
    }

    private static String welcomeText(String key, StudyStore studyStore) {
        return studyStore.firstContact(key)
                ? "Welcome to RemindBot! This is your first contact."
                : "Welcome back! Your study data is loaded.";
    }

    private static String resolveToken(String key, LinkStore linkStore) {
        if (linkStore != null && key != null && !key.isBlank()) {
            StudentLink link = linkStore.get(key);
            if (link != null && link.getGoogleAccessToken() != null && !link.getGoogleAccessToken().isBlank()) {
                return link.getGoogleAccessToken();
            }
        }
        return Main.findAnyLinkedGoogleToken(linkStore);
    }

    private static String chatReply(String message, String key, StudyStore studyStore,
                                    LinkStore linkStore, ClassroomService classroomService, HttpClient httpClient, ZoneId zone)
            throws Exception {
        String trimmed = message == null ? "" : message.trim().toLowerCase();
        if (trimmed.equals("reminders") || trimmed.equals("reminder") || trimmed.equals("due")) {
            String token = resolveToken(key, linkStore);
            return classroomService.getNextDeadlineAfterNewestTurnedIn(token, "");
        }
        if (trimmed.equals("2")) {
            StringBuilder sb = new StringBuilder("Checklist:\n");
            for (StudyStore.Item t : studyStore.tasks(key)) {
                sb.append("- ").append(t.done ? "✓ " : "✗ ").append(t.text).append('\n');
            }
            return sb.toString();
        }
        if (trimmed.equals("3")) {
            StringBuilder sb = new StringBuilder("Notes:\n");
            for (StudyStore.Item n : studyStore.notes(key)) sb.append("- ").append(n.text).append('\n');
            return sb.toString();
        }
        if (trimmed.equals("stats")) {
            LocalDate today = LocalDate.now(zone);
            int todayMin = studyStore.focusToday(key, today);
            int totalMin = studyStore.focusTotal(key);
            int streak = studyStore.streak(key, today);
            return "Today: " + todayMin + " min, Total: " + totalMin
                    + " min, Streak: " + streak + " days";
        }
        if (trimmed.equals("tip")) {
            return "Tip: Take a short walk and stretch for a few minutes.";
        }
        return "I don't understand: " + message;
    }

    private static String deadlineText(String key, LinkStore linkStore,
                                       ClassroomService classroomService, HttpClient httpClient) throws Exception {
        String token = resolveToken(key, linkStore);
        return classroomService.getNextDeadlineAfterNewestTurnedIn(token, "");
    }

    private static void sendText(HttpExchange ex, int code, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        if ("HEAD".equalsIgnoreCase(ex.getRequestMethod())) {
            ex.sendResponseHeaders(code, -1);
            ex.close();
            return;
        }
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}