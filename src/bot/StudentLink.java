package bot;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public class StudentLink {
    private static final DateTimeFormatter HM_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final String psid;
    private String googleAccessToken;
    private String googleRefreshToken;   // lets the server get new access tokens (they expire after ~1 hour)
    private long googleTokenExpiry;      // epoch seconds when the access token expires
    private String reminderTime;         // "HH:mm" 24-hour
    private String lastSentDate;         // "YYYY-MM-DD" so it sends once per day

    public StudentLink(String psid, String googleAccessToken, String googleRefreshToken,
                       long googleTokenExpiry, String reminderTime, String lastSentDate) {
        this.psid = psid;
        this.googleAccessToken = googleAccessToken == null ? "" : googleAccessToken;
        this.googleRefreshToken = googleRefreshToken == null ? "" : googleRefreshToken;
        this.googleTokenExpiry = googleTokenExpiry;
        this.reminderTime = normalizeTime(reminderTime);
        this.lastSentDate = lastSentDate == null ? "" : lastSentDate;
    }

    public String getPsid() {
        return psid;
    }

    public String getGoogleAccessToken() {
        return googleAccessToken;
    }

    public void setGoogleAccessToken(String googleAccessToken) {
        this.googleAccessToken = googleAccessToken == null ? "" : googleAccessToken;
    }

    public String getGoogleRefreshToken() {
        return googleRefreshToken;
    }

    public void setGoogleRefreshToken(String googleRefreshToken) {
        this.googleRefreshToken = googleRefreshToken == null ? "" : googleRefreshToken;
    }

    public long getGoogleTokenExpiry() {
        return googleTokenExpiry;
    }

    public void setGoogleTokenExpiry(long googleTokenExpiry) {
        this.googleTokenExpiry = googleTokenExpiry;
    }

    public boolean hasGoogle() {
        return !googleAccessToken.isBlank() || !googleRefreshToken.isBlank();
    }

    public String getReminderTime() {
        return reminderTime;
    }

    public void setReminderTime(String reminderTime) {
        this.reminderTime = normalizeTime(reminderTime);
    }

    public String getLastSentDate() {
        return lastSentDate;
    }

    public void setLastSentDate(String lastSentDate) {
        this.lastSentDate = lastSentDate == null ? "" : lastSentDate;
    }

    public LocalTime parsedReminderTime() {
        try {
            return LocalTime.parse(reminderTime, HM_FORMAT);
        } catch (Exception e) {
            return LocalTime.of(16, 45);
        }
    }

    public static String normalizeTime(String raw) {
        if (raw == null || raw.isBlank()) {
            return "16:45";
        }
        String trimmed = raw.trim();
        try {
            return LocalTime.parse(trimmed, HM_FORMAT).format(HM_FORMAT);
        } catch (Exception ignored) {
            try {
                return LocalTime.parse(trimmed, DateTimeFormatter.ofPattern("H:mm")).format(HM_FORMAT);
            } catch (Exception ignoredAgain) {
                return "16:45";
            }
        }
    }
}