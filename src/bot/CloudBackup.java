package bot;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Optional. Keeps a copy of the data files in Upstash Redis (free) so a host that wipes its disk
 * (Render free plan) does not lose your students. Needs UPSTASH_REDIS_REST_URL and UPSTASH_REDIS_REST_TOKEN.
 */
final class CloudBackup {
    private final HttpClient http = HttpClient.newHttpClient();
    private final String url;
    private final String token;
    private final Map<String, String> lastSent = new HashMap<>();
    private boolean safeToBackup = true;

    CloudBackup(String url, String token) {
        this.url = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        this.token = token;
    }

    boolean enabled() {
        return !url.isBlank() && !token.isBlank();
    }

    /** At startup: if the file is missing (fresh disk), download the last saved copy. */
    void restoreIfMissing(Path file) {
        if (!enabled() || Files.exists(file)) return;
        try {
            String body = command("[\"GET\",\"" + key(file) + "\"]");
            String value = Main.extractJsonString(body, "result");
            if (value != null) {
                if (file.getParent() != null) Files.createDirectories(file.getParent());
                Files.writeString(file, value, StandardCharsets.UTF_8);
                lastSent.put(key(file), value);
                System.out.println("[Backup] Restored " + file.getFileName());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            safeToBackup = false;
        } catch (Exception e) {
            // Never overwrite the cloud copy with an empty file after a failed restore
            safeToBackup = false;
            System.err.println("[Backup] Restore failed for " + file.getFileName() + ": " + e.getMessage());
        }
    }

    /** Called regularly: uploads the file only when it changed. */
    void backupIfChanged(Path file) {
        if (!enabled() || !safeToBackup || !Files.exists(file)) return;
        try {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            String k = key(file);
            if (content.equals(lastSent.get(k))) return;
            command("[\"SET\",\"" + k + "\",\"" + Main.escapeJson(content) + "\"]");
            lastSent.put(k, content);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            System.err.println("[Backup] Upload failed for " + file.getFileName() + ": " + e.getMessage());
        }
    }

    private static String key(Path file) {
        return "remindbot:" + file.getFileName();
    }

    private String command(String json) throws Exception {
        HttpResponse<String> res = http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .header("Authorization", "Bearer " + token)
                        .header("Content-Type", "application/json")
                        .timeout(java.time.Duration.ofSeconds(15))
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() / 100 != 2) {
            throw new IllegalStateException("HTTP " + res.statusCode() + " " + res.body());
        }
        return res.body();
    }
}