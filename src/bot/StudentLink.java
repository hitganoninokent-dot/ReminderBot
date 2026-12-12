package bot;

import java.time.LocalTime;
import java.time.format.DateTimeParseException;

public class StudentLink {
    private String psid;
    private String googleAccessToken;
    private String reminderTime;
    private String lastSentDate;
    private boolean messengerConnected;

    public StudentLink() {
        this.psid = "";
        this.googleAccessToken = "";
        this.reminderTime = "16:45";
        this.lastSentDate = "";
        this.messengerConnected = false;
    }

    public StudentLink(String psid) {
        this();
        this.psid = psid == null ? "" : psid.trim();
    }

    public String getPsid() {
        return psid == null ? "" : psid;
    }

    public void setPsid(String psid) {
        this.psid = psid == null ? "" : psid.trim();
    }

    public String getGoogleAccessToken() {
        return googleAccessToken == null ? "" : googleAccessToken;
    }

    public void setGoogleAccessToken(String googleAccessToken) {
        this.googleAccessToken = googleAccessToken == null ? "" : googleAccessToken.trim();
    }

    public String getReminderTime() {
        if (reminderTime == null || reminderTime.isBlank()) {
            return "16:45";
        }
        return reminderTime.trim();
    }

    public void setReminderTime(String reminderTime) {
        if (reminderTime == null || reminderTime.isBlank()) {
            this.reminderTime = "16:45";
            return;
        }
        try {
            LocalTime parsed = LocalTime.parse(reminderTime.trim());
            this.reminderTime = String.format("%02d:%02d", parsed.getHour(), parsed.getMinute());
        } catch (DateTimeParseException ignored) {
            this.reminderTime = "16:45";
        }
    }

    public LocalTime parsedReminderTime() {
        try {
            return LocalTime.parse(getReminderTime());
        } catch (DateTimeParseException ignored) {
            return LocalTime.of(16, 45);
        }
    }

    public String getLastSentDate() {
        return lastSentDate == null ? "" : lastSentDate;
    }

    public void setLastSentDate(String lastSentDate) {
        this.lastSentDate = lastSentDate == null ? "" : lastSentDate.trim();
    }

    public boolean isMessengerConnected() {
        return messengerConnected || (psid != null && !psid.isBlank()
                && !psid.startsWith("student_") && !psid.startsWith("fb_"));
    }

    public void setMessengerConnected(boolean messengerConnected) {
        this.messengerConnected = messengerConnected;
    }
}