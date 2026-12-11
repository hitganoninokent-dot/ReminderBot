package bot;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/** One student: their account key (Messenger PSID), reminder time and Google Classroom tokens. */
public class StudentLink {
    static final String DEFAULT_TIME = "16:45";
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    private final String psid;
    private volatile String reminderTime = DEFAULT_TIME;
    private volatile String lastSentDate = "";
    private volatile String googleAccessToken = "";
    private volatile String googleRefreshToken = "";
    private volatile long googleTokenExpiry = 0L;

    public StudentLink(String psid) {
        this.psid = psid;
    }

    public String getPsid() {
        return psid;
    }

    public String getReminderTime() {
        return reminderTime;
    }

    /** Accepts "HH:mm" or "HH:mm:ss"; ignores anything invalid. Returns true if it was saved. */
    boolean setReminderTime(String value) {
        if (value == null) return false;
        try {
            this.reminderTime = LocalTime.parse(value.trim()).format(HM);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public LocalTime parsedReminderTime() {
        try {
            return LocalTime.parse(reminderTime);
        } catch (Exception e) {
            return LocalTime.parse(DEFAULT_TIME);
        }
    }

    public String getLastSentDate() {
        return lastSentDate;
    }

    void setLastSentDate(String date) {
        this.lastSentDate = (date == null) ? "" : date;
    }

    public String getGoogleAccessToken() {
        return googleAccessToken;
    }

    public String getGoogleRefreshToken() {
        return googleRefreshToken;
    }

    public long getGoogleTokenExpiry() {
        return googleTokenExpiry;
    }

    public boolean hasGoogle() {
        return !googleAccessToken.isBlank() || !googleRefreshToken.isBlank();
    }

    /** A null/blank refresh token keeps the one we already have (Google only sends it on first consent). */
    void setGoogleTokens(String access, String refresh, long expiryEpochSeconds) {
        this.googleAccessToken = (access == null) ? "" : access;
        if (refresh != null && !refresh.isBlank()) {
            this.googleRefreshToken = refresh;
        }
        this.googleTokenExpiry = expiryEpochSeconds;
    }

    // ---------- Saving / loading ----------

    Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("psid", psid);
        m.put("reminderTime", reminderTime);
        m.put("lastSentDate", lastSentDate);
        m.put("googleAccessToken", googleAccessToken);
        m.put("googleRefreshToken", googleRefreshToken);
        m.put("googleTokenExpiry", googleTokenExpiry);
        return m;
    }

    static StudentLink fromMap(Map<String, Object> m) {
        String psid = Json.str(m, "psid");
        if (psid == null || psid.isBlank()) return null;
        StudentLink link = new StudentLink(psid);
        link.setReminderTime(Json.str(m, "reminderTime"));
        link.setLastSentDate(Json.str(m, "lastSentDate"));
        String access = Json.str(m, "googleAccessToken");
        String refresh = Json.str(m, "googleRefreshToken");
        link.setGoogleTokens(access, refresh, Json.num(m, "googleTokenExpiry", 0L));
        return link;
    }
}