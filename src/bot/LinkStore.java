package bot;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LinkStore {
    private final Path filePath;
    private final Map<String, StudentLink> links = new ConcurrentHashMap<>();

    public LinkStore(Path filePath) {
        this.filePath = filePath;
        load();
    }

    public synchronized StudentLink get(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        return links.get(key.trim());
    }

    public synchronized StudentLink getOrCreate(String key) {
        String cleanKey = (key == null || key.isBlank()) ? "default_student" : key.trim();
        StudentLink link = links.computeIfAbsent(cleanKey, k -> {
            StudentLink created = new StudentLink(k);
            if (!k.startsWith("student_") && !k.startsWith("fb_")) {
                created.setMessengerConnected(true);
            }
            return created;
        });
        if (link.getPsid().isBlank()) {
            link.setPsid(cleanKey);
        }
        persist();
        return link;
    }

    public synchronized void markMessengerConnected(String key, String realPsid) {
        String cleanKey = (key == null || key.isBlank()) ? "default_student" : key.trim();
        StudentLink link = getOrCreate(cleanKey);
        link.setMessengerConnected(true);
        if (realPsid != null && !realPsid.isBlank()) {
            link.setPsid(realPsid.trim());
        }
        persist();
    }

    public synchronized void saveToken(String key, String accessToken) {
        StudentLink link = getOrCreate(key);
        link.setGoogleAccessToken(accessToken);
        persist();
    }

    public synchronized void saveReminderTime(String key, String reminderTime) {
        StudentLink link = getOrCreate(key);
        link.setReminderTime(reminderTime);
        persist();
    }

    public synchronized void markSentToday(String key, String todayStr) {
        StudentLink link = getOrCreate(key);
        link.setLastSentDate(todayStr);
        persist();
    }

    public synchronized List<StudentLink> allLinks() {
        return new ArrayList<>(links.values());
    }

    private void load() {
        if (filePath == null || !Files.exists(filePath)) {
            return;
        }
        try {
            String json = Files.readString(filePath, StandardCharsets.UTF_8).trim();
            if (json.isEmpty() || !json.startsWith("[")) {
                return;
            }
            Pattern objPattern = Pattern.compile("\\{[^{}]*\\}");
            Matcher m = objPattern.matcher(json);
            while (m.find()) {
                String obj = m.group();
                String psid = extractField(obj, "psid");
                if (psid == null || psid.isBlank()) {
                    continue;
                }
                StudentLink item = new StudentLink(psid);
                item.setGoogleAccessToken(extractField(obj, "googleAccessToken"));
                item.setReminderTime(extractField(obj, "reminderTime"));
                item.setLastSentDate(extractField(obj, "lastSentDate"));
                String connected = extractField(obj, "messengerConnected");
                item.setMessengerConnected("true".equalsIgnoreCase(connected));
                links.put(psid, item);
            }
        } catch (IOException ignored) {
        }
    }

    private void persist() {
        if (filePath == null) {
            return;
        }
        try {
            if (filePath.getParent() != null) {
                Files.createDirectories(filePath.getParent());
            }
            StringBuilder sb = new StringBuilder("[\n");
            List<StudentLink> snapshot = new ArrayList<>(links.values());
            for (int i = 0; i < snapshot.size(); i++) {
                StudentLink s = snapshot.get(i);
                sb.append("  {\n")
                        .append("    \"psid\": \"").append(escape(s.getPsid())).append("\",\n")
                        .append("    \"googleAccessToken\": \"").append(escape(s.getGoogleAccessToken())).append("\",\n")
                        .append("    \"reminderTime\": \"").append(escape(s.getReminderTime())).append("\",\n")
                        .append("    \"lastSentDate\": \"").append(escape(s.getLastSentDate())).append("\",\n")
                        .append("    \"messengerConnected\": ").append(s.isMessengerConnected()).append("\n")
                        .append("  }").append(i < snapshot.size() - 1 ? "," : "").append("\n");
            }
            sb.append("]\n");
            Files.writeString(filePath, sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("[LinkStore] Failed to save student_links.json: " + e.getMessage());
        }
    }

    private static String extractField(String jsonObj, String field) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(jsonObj);
        if (m.find()) {
            return m.group(1).replace("\\\"", "\"").replace("\\\\", "\\").replace("\\n", "\n");
        }
        Matcher b = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*(true|false)").matcher(jsonObj);
        return b.find() ? b.group(1) : null;
    }

    private static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }
}