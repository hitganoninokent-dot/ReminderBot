package bot;

import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/** Keeps each student's checklist, notes and focus minutes (shared by the website and Messenger). */
public class StudyStore {
    public static class Item {
        public final String id;
        public final String text;
        public boolean done;

        Item(String id, String text, boolean done) {
            this.id = id;
            this.text = text;
            this.done = done;
        }
    }

    private static final int MAX_ITEMS = 100;

    private final Path file;
    private final Map<String, List<Item>> tasks = new HashMap<>();
    private final Map<String, List<Item>> notes = new HashMap<>();
    private final Map<String, TreeMap<String, Integer>> focus = new HashMap<>();
    private final Set<String> welcomed = new HashSet<>();

    public StudyStore(Path file) {
        this.file = file;
        load();
    }

    // ---------- checklist ----------

    public synchronized List<Item> tasks(String key) {
        return new ArrayList<>(tasks.getOrDefault(key, List.of()));
    }

    public synchronized Item addTask(String key, String text) {
        List<Item> list = tasks.computeIfAbsent(key, k -> new ArrayList<>());
        if (list.size() >= MAX_ITEMS) return null;
        Item it = new Item(newId(), clean(text, 300), false);
        list.add(it);
        save();
        return it;
    }

    /** Toggles by id. Returns the item or null if not found. */
    public synchronized Item toggleTask(String key, String id) {
        for (Item it : tasks.getOrDefault(key, List.of())) {
            if (it.id.equals(id)) {
                it.done = !it.done;
                save();
                return it;
            }
        }
        return null;
    }

    /** Toggles by 1-based position (used by chat: "done 2"). */
    public synchronized Item toggleTaskAt(String key, int position) {
        List<Item> list = tasks.getOrDefault(key, List.of());
        if (position < 1 || position > list.size()) return null;
        return toggleTask(key, list.get(position - 1).id);
    }

    public synchronized boolean deleteTask(String key, String id) {
        boolean removed = tasks.getOrDefault(key, new ArrayList<>()).removeIf(i -> i.id.equals(id));
        if (removed) save();
        return removed;
    }

    public synchronized Item deleteTaskAt(String key, int position) {
        List<Item> list = tasks.getOrDefault(key, List.of());
        if (position < 1 || position > list.size()) return null;
        Item it = list.get(position - 1);
        deleteTask(key, it.id);
        return it;
    }

    // ---------- notes ----------

    public synchronized List<Item> notes(String key) {
        return new ArrayList<>(notes.getOrDefault(key, List.of()));
    }

    public synchronized Item addNote(String key, String text) {
        List<Item> list = notes.computeIfAbsent(key, k -> new ArrayList<>());
        if (list.size() >= MAX_ITEMS) return null;
        Item it = new Item(newId(), clean(text, 1000), false);
        list.add(it);
        save();
        return it;
    }

    public synchronized boolean deleteNote(String key, String id) {
        boolean removed = notes.getOrDefault(key, new ArrayList<>()).removeIf(i -> i.id.equals(id));
        if (removed) save();
        return removed;
    }

    public synchronized Item deleteNoteAt(String key, int position) {
        List<Item> list = notes.getOrDefault(key, List.of());
        if (position < 1 || position > list.size()) return null;
        Item it = list.get(position - 1);
        deleteNote(key, it.id);
        return it;
    }

    // ---------- focus minutes and streak ----------

    public synchronized void addFocus(String key, int minutes, LocalDate day) {
        if (minutes < 1 || minutes > 600) return;
        TreeMap<String, Integer> log = focus.computeIfAbsent(key, k -> new TreeMap<>());
        log.merge(day.toString(), minutes, Integer::sum);
        save();
    }

    public synchronized int focusToday(String key, LocalDate today) {
        return focus.getOrDefault(key, new TreeMap<>()).getOrDefault(today.toString(), 0);
    }

    public synchronized int focusTotal(String key) {
        int sum = 0;
        for (int v : focus.getOrDefault(key, new TreeMap<>()).values()) sum += v;
        return sum;
    }

    /** Consecutive days with focus time, counting back from today (or yesterday if today is still empty). */
    public synchronized int streak(String key, LocalDate today) {
        TreeMap<String, Integer> log = focus.getOrDefault(key, new TreeMap<>());
        LocalDate day = log.getOrDefault(today.toString(), 0) > 0 ? today : today.minusDays(1);
        int count = 0;
        while (log.getOrDefault(day.toString(), 0) > 0) {
            count++;
            day = day.minusDays(1);
        }
        return count;
    }

    // ---------- welcome flag ----------

    /** True only the first time this student ever messages the bot. */
    public synchronized boolean firstContact(String key) {
        if (welcomed.add(key)) {
            save();
            return true;
        }
        return false;
    }

    // ---------- file handling ----------

    private static String newId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private static String clean(String s, int max) {
        String t = s == null ? "" : s.replace("\t", " ").replace("\r", " ").replace("\n", " ").trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String dec(String s) {
        return URLDecoder.decode(s, StandardCharsets.UTF_8);
    }

    private void load() {
        if (!Files.exists(file)) return;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String[] p = line.split("\t", -1);
                try {
                    switch (p[0]) {
                        case "T" -> tasks.computeIfAbsent(dec(p[1]), k -> new ArrayList<>())
                                .add(new Item(p[2], dec(p[4]), "1".equals(p[3])));
                        case "N" -> notes.computeIfAbsent(dec(p[1]), k -> new ArrayList<>())
                                .add(new Item(p[2], dec(p[3]), false));
                        case "F" -> focus.computeIfAbsent(dec(p[1]), k -> new TreeMap<>())
                                .put(p[2], Integer.parseInt(p[3]));
                        case "W" -> welcomed.add(dec(p[1]));
                        default -> { }
                    }
                } catch (RuntimeException badLine) {
                    System.err.println("[StudyStore] Skipped bad line: " + line);
                }
            }
        } catch (IOException e) {
            System.err.println("[StudyStore] Could not read " + file + ": " + e.getMessage());
        }
    }

    private void save() {
        StringBuilder sb = new StringBuilder();
        tasks.forEach((k, list) -> list.forEach(i ->
                sb.append("T\t").append(enc(k)).append('\t').append(i.id).append('\t')
                        .append(i.done ? "1" : "0").append('\t').append(enc(i.text)).append('\n')));
        notes.forEach((k, list) -> list.forEach(i ->
                sb.append("N\t").append(enc(k)).append('\t').append(i.id).append('\t')
                        .append(enc(i.text)).append('\n')));
        focus.forEach((k, log) -> log.forEach((d, m) ->
                sb.append("F\t").append(enc(k)).append('\t').append(d).append('\t').append(m).append('\n')));
        welcomed.forEach(k -> sb.append("W\t").append(enc(k)).append('\n'));
        try {
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, sb.toString(), StandardCharsets.UTF_8);
            Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            System.err.println("[StudyStore] Could not save: " + e.getMessage());
        }
    }
}