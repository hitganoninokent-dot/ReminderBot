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
    private final Path storageFile;
    private final Map<String, StudentLink> linksByPsid = new ConcurrentHashMap<>();

    public LinkStore(Path storageFile) {
        this.storageFile = storageFile;
        loadFromDisk();
    }

    public StudentLink getOrCreate(String psid) {
        return linksByPsid.computeIfAbsent(
                psid,
                id -> new StudentLink(id, "", "", 0L, "16:45", "")
        );
    }

    public StudentLink get(String psid) {
        return linksByPsid.get(psid);
    }

    public List<StudentLink> allLinks() {
        return new ArrayList<>(linksByPsid.values());
    }

    /** Saves Google tokens. A null/blank refreshToken keeps the one already stored. */
    public synchronized void saveGoogleTokens(String psid, String accessToken, String refreshToken, long expiryEpochSec) {
        StudentLink link = getOrCreate(psid);
        link.setGoogleAccessToken(accessToken);
        if (refreshToken != null && !refreshToken.isBlank()) {
            link.setGoogleRefreshToken(refreshToken);
        }
        link.setGoogleTokenExpiry(expiryEpochSec);
        persistToDisk();
    }

    public synchronized void saveReminderTime(String psid, String timeHhMm) {
        StudentLink link = getOrCreate(psid);
        link.setReminderTime(timeHhMm);
        // Reset lastSentDate when time changes so testing a new time today works cleanly
        link.setLastSentDate("");
        persistToDisk();
    }

    public synchronized void markSentToday(String psid, String yyyyMmDd) {
        StudentLink link = linksByPsid.get(psid);
        if (link != null) {
            link.setLastSentDate(yyyyMmDd);
            persistToDisk();
        }
    }

    private void loadFromDisk() {
        if (!Files.exists(storageFile)) {
            return;
        }
        try {
            String json = Files.readString(storageFile, StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("\\{[^{}]*\\}").matcher(json);
            while (m.find()) {
                String obj = m.group();
                String psid = extractString(obj, "psid");
                if (psid != null && !psid.isBlank()) {
                    String token = extractString(obj, "googleAccessToken");
                    String refresh = extractString(obj, "googleRefreshToken");
                    String expiryStr = extractString(obj, "googleTokenExpiry");
                    String time = extractString(obj, "reminderTime");
                    String lastSent = extractString(obj, "lastSentDate");
                    long expiry = 0L;
                    try {
                        if (expiryStr != null && !expiryStr.isBlank()) expiry = Long.parseLong(expiryStr);
                    } catch (NumberFormatException ignored) {
                    }
                    linksByPsid.put(psid, new StudentLink(
                            psid,
                            token == null ? "" : token,
                            refresh == null ? "" : refresh,
                            expiry,
                            time == null ? "16:45" : time,
                            lastSent == null ? "" : lastSent
                    ));
                }
            }
        } catch (IOException e) {
            System.err.println("[LinkStore] Load error: " + e.getMessage());
        }
    }

    private void persistToDisk() {
        try {
            StringBuilder sb = new StringBuilder("[\n");
            List<StudentLink> list = new ArrayList<>(linksByPsid.values());
            for (int i = 0; i < list.size(); i++) {
                StudentLink s = list.get(i);
                sb.append("  {\"psid\":\"").append(escape(s.getPsid())).append("\",")
                        .append("\"googleAccessToken\":\"").append(escape(s.getGoogleAccessToken())).append("\",")
                        .append("\"googleRefreshToken\":\"").append(escape(s.getGoogleRefreshToken())).append("\",")
                        .append("\"googleTokenExpiry\":\"").append(s.getGoogleTokenExpiry()).append("\",")
                        .append("\"reminderTime\":\"").append(escape(s.getReminderTime())).append("\",")
                        .append("\"lastSentDate\":\"").append(escape(s.getLastSentDate())).append("\"}");
                if (i < list.size() - 1) {
                    sb.append(",");
                }
                sb.append("\n");
            }
            sb.append("]");
            if (storageFile.getParent() != null) {
                Files.createDirectories(storageFile.getParent());
            }
            Files.writeString(storageFile, sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("[LinkStore] Save error: " + e.getMessage());
        }
    }

    private static String extractString(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(json);
        return m.find() ? m.group(1).replace("\\\"", "\"").replace("\\\\", "\\") : null;
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}