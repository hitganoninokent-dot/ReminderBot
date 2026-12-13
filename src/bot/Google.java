package bot;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

final class Google {
    private Google() {}

    static final class ReauthException extends RuntimeException {
        ReauthException(String m) { super(m); }
    }

    private static final String API = "https://classroom.googleapis.com/v1";
    private static final String SCOPES = String.join(" ",
            "openid", "email", "profile",
            "https://www.googleapis.com/auth/classroom.courses.readonly",
            "https://www.googleapis.com/auth/classroom.coursework.me.readonly",
            "https://www.googleapis.com/auth/classroom.student-submissions.me.readonly");

    private record Cached(long at, List<Task> tasks) {}
    private static final Map<String, Cached> CACHE = new ConcurrentHashMap<>();

    static String authUrl(String state) {
        return "https://accounts.google.com/o/oauth2/v2/auth"
                + "?client_id=" + Util.urlEnc(Config.GOOGLE_CLIENT_ID)
                + "&redirect_uri=" + Util.urlEnc(Config.GOOGLE_REDIRECT)
                + "&response_type=code&access_type=offline&include_granted_scopes=true"
                // always ask for the Google password again (never reuse the signed-in account),
                // and pre-select the school domain on Google's page
                + "&prompt=" + Util.urlEnc("login consent")
                + "&hd=" + Util.urlEnc(Config.ALLOWED_DOMAIN)
                + "&scope=" + Util.urlEnc(SCOPES)
                + "&state=" + Util.urlEnc(state);
    }

    static Map<String, Object> exchange(String code) {
        Http.Resp r = Http.postForm("https://oauth2.googleapis.com/token", Map.of(
                "code", code,
                "client_id", Config.GOOGLE_CLIENT_ID,
                "client_secret", Config.GOOGLE_CLIENT_SECRET,
                "redirect_uri", Config.GOOGLE_REDIRECT,
                "grant_type", "authorization_code"));
        if (!r.ok()) throw new IllegalStateException("Google token error: " + r.body());
        return r.json();
    }

    static Map<String, Object> userInfo(String accessToken) {
        Http.Resp r = Http.get("https://www.googleapis.com/oauth2/v2/userinfo", "Authorization", "Bearer " + accessToken);
        if (!r.ok()) throw new IllegalStateException("Google userinfo error: " + r.body());
        return r.json();
    }

    /** The "hd" hint on Google's page is only cosmetic, so the server must check the account itself. */
    static boolean isSchoolAccount(Map<String, Object> me) {
        String email = Json.str(me, "email");
        if (email == null) return false;
        boolean verified = "true".equals(String.valueOf(me.get("verified_email")));
        String hd = Json.str(me, "hd");
        return verified
                && email.toLowerCase().endsWith("@" + Config.ALLOWED_DOMAIN)
                && (hd == null || hd.equalsIgnoreCase(Config.ALLOWED_DOMAIN));
    }

    /** Take back the permissions we were just granted by a non-school account. */
    static void revoke(String token) {
        try {
            if (token != null) Http.postForm("https://oauth2.googleapis.com/revoke", Map.of("token", token));
        } catch (Exception ignored) { }
    }

    private static String accessToken(Store.Student s) {
        Http.Resp r = Http.postForm("https://oauth2.googleapis.com/token", Map.of(
                "client_id", Config.GOOGLE_CLIENT_ID,
                "client_secret", Config.GOOGLE_CLIENT_SECRET,
                "refresh_token", Util.dec(s.refreshTokenEnc),
                "grant_type", "refresh_token"));
        if (!r.ok()) {
            if (r.body().contains("invalid_grant")) {
                s.needsRelogin = true;
                Store.save();
                throw new ReauthException("Google access was revoked or expired");
            }
            throw new IllegalStateException("Google refresh error: " + r.body());
        }
        return Json.str(r.json(), "access_token");
    }

    private static Map<String, Object> getJson(String url, String token) {
        Http.Resp r = Http.get(url, "Authorization", "Bearer " + token);
        if (r.status() == 401) throw new ReauthException("Google rejected the token");
        if (!r.ok()) throw new IllegalStateException("Classroom API " + r.status() + ": " + r.body());
        return r.json();
    }

    static List<Task> pending(Store.Student s) {
        Cached c = CACHE.get(s.id);
        if (c != null && System.currentTimeMillis() - c.at() < 45_000) return c.tasks();
        if (s.refreshTokenEnc == null) return List.of();

        String token = accessToken(s);
        List<Task> out = new ArrayList<>();
        Map<String, Object> courses = getJson(API + "/courses?studentId=me&courseStates=ACTIVE&pageSize=50", token);
        for (Object co : Json.asList(courses.get("courses"))) {
            Map<String, Object> course = Json.asObject(co);
            String cid = Json.str(course, "id");
            if (cid == null) continue;
            Map<String, Object> work = getJson(API + "/courses/" + cid + "/courseWork?courseWorkStates=PUBLISHED&pageSize=100", token);
            Map<String, Object> subs = getJson(API + "/courses/" + cid + "/courseWork/-/studentSubmissions?userId=me&pageSize=100", token);

            Map<String, String> state = new HashMap<>();
            for (Object so : Json.asList(subs.get("studentSubmissions"))) {
                Map<String, Object> sub = Json.asObject(so);
                state.put(String.valueOf(sub.get("courseWorkId")), String.valueOf(sub.get("state")));
            }
            for (Object wo : Json.asList(work.get("courseWork"))) {
                Map<String, Object> w = Json.asObject(wo);
                String id = Json.str(w, "id");
                String st = state.get(id);
                if (id == null || st == null || st.equals("TURNED_IN") || st.equals("RETURNED")) continue;

                Instant due = null;
                Map<String, Object> d = Json.asObject(w.get("dueDate"));
                if (!d.isEmpty()) {
                    Map<String, Object> t = Json.asObject(w.get("dueTime"));
                    int hh = t.isEmpty() ? 15 : (int) Json.num(t, "hours", 0);
                    int mm = t.isEmpty() ? 59 : (int) Json.num(t, "minutes", 0);
                    due = LocalDateTime.of((int) Json.num(d, "year", 1970), (int) Json.num(d, "month", 1),
                            (int) Json.num(d, "day", 1), hh, mm).toInstant(ZoneOffset.UTC);
                }
                if (due != null && due.isBefore(Instant.now().minus(14, ChronoUnit.DAYS))) continue;
                out.add(new Task(id, Json.str(course, "name"), Json.str(w, "title"), due, Json.str(w, "alternateLink")));
            }
        }
        out.sort(Comparator.comparing(Task::due, Comparator.nullsLast(Comparator.naturalOrder())));
        CACHE.put(s.id, new Cached(System.currentTimeMillis(), out));
        return out;
    }
}
