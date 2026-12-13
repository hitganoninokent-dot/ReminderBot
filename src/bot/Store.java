package bot;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Keeps all data in memory and saves it as ONE JSON document:
 *   - to Supabase (free Postgres, via its web API) when SUPABASE_URL + SUPABASE_KEY are set
 *   - otherwise to the file data.json (Render free plan erases it on every redeploy)
 */
final class Store {
    private Store() {}

    static final class Student {
        String id;                // Google account id
        String email, name;
        String refreshTokenEnc;   // encrypted Google refresh token
        String fbId, fbName;
        String psid;              // Messenger id (set after "Get Started")
        String linkToken;         // secret used in the m.me link
        boolean remindersEnabled = true, needsRelogin, welcomed;
        long snoozedUntil;        // epoch millis

        Map<String, Object> toMap() {
            return Util.map("id", id, "email", email, "name", name, "refreshTokenEnc", refreshTokenEnc,
                    "fbId", fbId, "fbName", fbName, "psid", psid, "linkToken", linkToken,
                    "remindersEnabled", remindersEnabled, "needsRelogin", needsRelogin,
                    "welcomed", welcomed, "snoozedUntil", snoozedUntil);
        }

        static Student fromMap(Map<String, Object> m) {
            Student s = new Student();
            s.id = Json.str(m, "id");
            s.email = Json.str(m, "email");
            s.name = Json.str(m, "name");
            s.refreshTokenEnc = Json.str(m, "refreshTokenEnc");
            s.fbId = Json.str(m, "fbId");
            s.fbName = Json.str(m, "fbName");
            s.psid = Json.str(m, "psid");
            s.linkToken = Json.str(m, "linkToken");
            s.remindersEnabled = !Boolean.FALSE.equals(m.get("remindersEnabled"));
            s.needsRelogin = Boolean.TRUE.equals(m.get("needsRelogin"));
            s.welcomed = Boolean.TRUE.equals(m.get("welcomed"));
            s.snoozedUntil = Json.num(m, "snoozedUntil", 0);
            return s;
        }
    }

    private static final Map<String, Student> students = new LinkedHashMap<>();
    private static final Map<String, Long> sent = new HashMap<>();            // reminders already sent
    private static final Map<String, List<String[]>> history = new HashMap<>(); // chat memory
    private static boolean dirty = false;

    private static final ExecutorService SAVER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "saver");
        t.setDaemon(true);
        return t;
    });

    // ---------------- students ----------------

    static synchronized Student upsertGoogle(String googleId, String email, String name, String refreshEnc) {
        Student s = students.get(googleId);
        if (s == null) {
            s = new Student();
            s.id = googleId;
            s.linkToken = Util.rand(12);
            students.put(googleId, s);
        }
        s.email = email;
        s.name = name;
        s.needsRelogin = false;
        if (refreshEnc != null) s.refreshTokenEnc = refreshEnc;
        save();
        return s;
    }

    static synchronized Student byId(String id) { return id == null ? null : students.get(id); }

    static synchronized Student byLink(String token) {
        if (token == null) return null;
        for (Student s : students.values()) if (token.equals(s.linkToken)) return s;
        return null;
    }

    static synchronized Student byPsid(String psid) {
        if (psid == null) return null;
        for (Student s : students.values()) if (psid.equals(s.psid)) return s;
        return null;
    }

    static synchronized List<Student> all() { return new ArrayList<>(students.values()); }

    static synchronized void linkPsid(Student s, String psid) {
        for (Student o : students.values()) if (o != s && psid.equals(o.psid)) o.psid = null;
        s.psid = psid;
        save();
    }

    // ---------------- chat memory ----------------

    static synchronized void addMsg(String studentId, String role, String content) {
        List<String[]> l = history.computeIfAbsent(studentId, k -> new ArrayList<>());
        l.add(new String[]{role, content});
        while (l.size() > 40) l.remove(0);
        save();
    }

    /** Last messages, with same-role neighbours merged and starting with a "user" message. */
    static synchronized List<String[]> history(String studentId, int limit) {
        List<String[]> l = history.getOrDefault(studentId, List.of());
        List<String[]> out = new ArrayList<>();
        for (String[] m : l.subList(Math.max(0, l.size() - limit), l.size())) {
            if (!out.isEmpty() && out.get(out.size() - 1)[0].equals(m[0])) {
                String[] last = out.get(out.size() - 1);
                out.set(out.size() - 1, new String[]{last[0], last[1] + "\n" + m[1]});
            } else {
                out.add(new String[]{m[0], m[1]});
            }
        }
        while (!out.isEmpty() && !out.get(0)[0].equals("user")) out.remove(0);
        return out;
    }

    // ---------------- reminder log ----------------

    static synchronized boolean wasSent(String key) { return sent.containsKey(key); }

    static synchronized void markSent(String key) {
        sent.put(key, System.currentTimeMillis());
        long cutoff = System.currentTimeMillis() - 30L * 24 * 3600 * 1000;
        sent.values().removeIf(t -> t < cutoff);
        save();
    }

    // ---------------- saving / loading ----------------

    static void save() {
        synchronized (Store.class) { dirty = true; }
        SAVER.submit(Store::flushNow);
    }

    static void flushNow() {
        String json;
        synchronized (Store.class) {
            if (!dirty) return;
            dirty = false;
            json = snapshot();
        }
        try {
            write(json);
        } catch (Exception e) {
            System.err.println("[Store] SAVE FAILED: " + e.getMessage());
            synchronized (Store.class) { dirty = true; }
        }
    }

    private static String snapshot() {
        List<Object> st = new ArrayList<>();
        for (Student s : students.values()) st.add(s.toMap());
        Map<String, Object> hist = new LinkedHashMap<>();
        for (Map.Entry<String, List<String[]>> e : history.entrySet()) {
            List<Object> l = new ArrayList<>();
            for (String[] m : e.getValue()) l.add(Util.map("r", m[0], "c", m[1]));
            hist.put(e.getKey(), l);
        }
        return Json.stringify(Util.map("students", st, "sent", new LinkedHashMap<String, Object>(sent), "history", hist));
    }

    private static boolean useSupabase() { return !Config.SUPABASE_URL.isEmpty() && !Config.SUPABASE_KEY.isEmpty(); }

    private static String[] sbHeaders() {
        // Old-style keys are JWTs (contain dots) and also need the Authorization header.
        if (Config.SUPABASE_KEY.contains("."))
            return new String[]{"apikey", Config.SUPABASE_KEY, "Authorization", "Bearer " + Config.SUPABASE_KEY};
        return new String[]{"apikey", Config.SUPABASE_KEY};
    }

    private static void write(String json) throws Exception {
        if (useSupabase()) {
            String[] base = sbHeaders();
            String[] h = Arrays.copyOf(base, base.length + 2);
            h[base.length] = "Prefer";
            h[base.length + 1] = "resolution=merge-duplicates,return=minimal";
            String body = Json.stringify(List.of(Util.map("id", 1, "data", json)));
            Http.Resp r = Http.postJson(Config.SUPABASE_URL + "/rest/v1/bot_state", body, h);
            if (!r.ok()) throw new IllegalStateException("Supabase " + r.status() + ": " + r.body());
        } else {
            Files.writeString(Path.of("data.json"), json, StandardCharsets.UTF_8);
        }
    }

    /** Called once at startup. */
    static void init() {
        String text = null;
        try {
            if (useSupabase()) {
                Http.Resp r = Http.get(Config.SUPABASE_URL + "/rest/v1/bot_state?id=eq.1&select=data", sbHeaders());
                if (!r.ok()) throw new IllegalStateException("Supabase " + r.status() + ": " + r.body()
                        + "  (did you create the bot_state table? see README step 3)");
                List<Object> rows = Json.asList(Json.parse(r.body()));
                if (!rows.isEmpty()) text = Json.str(Json.asObject(rows.get(0)), "data");
                System.out.println("[Store] Using Supabase database.");
            } else {
                Path p = Path.of("data.json");
                if (Files.exists(p)) text = Files.readString(p, StandardCharsets.UTF_8);
                System.out.println("[Store] No Supabase set: using data.json (data is lost when Render redeploys!)");
            }
        } catch (Exception e) {
            throw new IllegalStateException("Cannot load data: " + e.getMessage(), e);
        }
        if (text == null || text.isBlank()) return;
        Map<String, Object> root = Json.parseObject(text);
        for (Object o : Json.asList(root.get("students"))) {
            Student s = Student.fromMap(Json.asObject(o));
            if (s.id != null) students.put(s.id, s);
        }
        for (Map.Entry<String, Object> e : Json.asObject(root.get("sent")).entrySet())
            if (e.getValue() instanceof Number n) sent.put(e.getKey(), n.longValue());
        for (Map.Entry<String, Object> e : Json.asObject(root.get("history")).entrySet()) {
            List<String[]> l = new ArrayList<>();
            for (Object m : Json.asList(e.getValue())) {
                Map<String, Object> mm = Json.asObject(m);
                l.add(new String[]{Json.str(mm, "r"), Json.str(mm, "c")});
            }
            history.put(e.getKey(), l);
        }
        System.out.println("[Store] Loaded " + students.size() + " student(s).");
    }
}
