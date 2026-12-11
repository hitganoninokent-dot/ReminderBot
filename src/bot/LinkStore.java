package bot;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Keeps every student's settings in memory and saves them to a JSON file after each change. */
public class LinkStore {
    private final Path file;
    private final Map<String, StudentLink> links = new ConcurrentHashMap<>();

    public LinkStore(Path file) {
        this.file = file;
        load();
    }

    public List<StudentLink> allLinks() {
        return new ArrayList<>(links.values());
    }

    /** Returns the student for this key, or null if none (or key is null/blank). */
    public StudentLink get(String key) {
        if (key == null || key.isBlank()) return null;
        return links.get(key);
    }

    public StudentLink getOrCreate(String key) {
        StudentLink existing = links.get(key);
        if (existing != null) return existing;
        StudentLink created = links.computeIfAbsent(key, StudentLink::new);
        save();
        return created;
    }

    public void saveReminderTime(String key, String time) {
        StudentLink link = getOrCreate(key);
        if (link.setReminderTime(time)) {
            save();
        }
    }

    public void saveGoogleTokens(String key, String access, String refresh, long expiryEpochSeconds) {
        getOrCreate(key).setGoogleTokens(access, refresh, expiryEpochSeconds);
        save();
    }

    public void markSentToday(String key, String date) {
        StudentLink link = get(key);
        if (link != null) {
            link.setLastSentDate(date);
            save();
        }
    }

    // ---------- File handling ----------

    private void load() {
        if (!Files.exists(file)) return;
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            Map<String, Object> root = Json.parseObject(text);
            for (Object o : Json.asList(root.get("students"))) {
                StudentLink link = StudentLink.fromMap(Json.asObject(o));
                if (link != null) links.put(link.getPsid(), link);
            }
            System.out.println("[LinkStore] Loaded " + links.size() + " student(s) from " + file);
        } catch (IOException | RuntimeException e) {
            System.err.println("[LinkStore] Could not read " + file + ": " + e.getMessage());
        }
    }

    private synchronized void save() {
        try {
            List<Object> students = new ArrayList<>();
            for (StudentLink l : links.values()) students.add(l.toMap());
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("students", students);

            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, Json.stringify(root), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            System.err.println("[LinkStore] Could not save " + file + ": " + e.getMessage());
        }
    }
}