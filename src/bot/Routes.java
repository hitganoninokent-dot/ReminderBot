package bot;

import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Login pages, dashboard API, and the Messenger webhook. */
final class Routes {
    private Routes() {}

    // ---------------- Google sign-in ----------------

    static void googleLogin(HttpExchange x) throws IOException {
        String state = Util.rand(16);
        Web.setCookie(x, "gs", state, 600);
        Web.redirect(x, Google.authUrl(state));
    }

    static void googleCallback(HttpExchange x, Map<String, String> q) throws IOException {
        try {
            String code = q.get("code"), state = q.get("state");
            if (code == null || !Util.safeEquals(state, Web.cookie(x, "gs"))) {
                Web.redirect(x, "/?error=google");
                return;
            }
            Map<String, Object> tok = Google.exchange(code);
            String refresh = Json.str(tok, "refresh_token");
            Map<String, Object> me = Google.userInfo(Json.str(tok, "access_token"));
            Store.Student s = Store.upsertGoogle(Json.str(me, "id"), Json.str(me, "email"), Json.str(me, "name"),
                    refresh == null ? null : Util.enc(refresh));
            Web.setCookie(x, "rb", Util.sign(s.id), 30 * 24 * 3600);
            Web.redirect(x, "/dashboard.html");
        } catch (Exception e) {
            System.err.println("[Google] " + e.getMessage());
            Web.redirect(x, "/?error=google");
        }
    }

    // ---------------- Facebook sign-in ----------------

    static void facebookLogin(HttpExchange x) throws IOException {
        if (Web.current(x) == null) { Web.redirect(x, "/"); return; }
        String state = Util.rand(16);
        Web.setCookie(x, "fs", state, 600);
        Web.redirect(x, Facebook.loginUrl(state));
    }

    static void facebookCallback(HttpExchange x, Map<String, String> q) throws IOException {
        try {
            Store.Student s = Web.current(x);
            String code = q.get("code"), state = q.get("state");
            if (s == null || code == null || !Util.safeEquals(state, Web.cookie(x, "fs"))) {
                Web.redirect(x, "/dashboard.html?error=facebook");
                return;
            }
            Map<String, Object> me = Facebook.me(Facebook.exchangeCode(code));
            s.fbId = Json.str(me, "id");
            s.fbName = Json.str(me, "name");
            Store.save();
            Web.redirect(x, "/dashboard.html");
        } catch (Exception e) {
            System.err.println("[Facebook] " + e.getMessage());
            Web.redirect(x, "/dashboard.html?error=facebook");
        }
    }

    // "Open Messenger" button -> m.me link with the student's private token
    static void goMessenger(HttpExchange x) throws IOException {
        Store.Student s = Web.current(x);
        if (s == null) { Web.redirect(x, "/"); return; }
        if (s.fbId == null) { Web.redirect(x, "/dashboard.html?error=need_facebook"); return; }
        Web.redirect(x, "https://m.me/" + Config.FB_PAGE + "?ref=" + s.linkToken);
    }

    // ---------------- dashboard API ----------------

    static void me(HttpExchange x) throws IOException {
        Store.Student s = Web.current(x);
        if (s == null) { Web.json(x, 401, Util.map("error", "not_logged_in")); return; }
        Web.json(x, 200, Util.map("name", s.name, "email", s.email,
                "facebookConnected", s.fbId != null, "facebookName", s.fbName,
                "messengerLinked", s.psid != null, "remindersEnabled", s.remindersEnabled,
                "needsRelogin", s.needsRelogin, "botName", Config.BOT_NAME,
                "linkCode", s.linkToken));
    }

    static void tasks(HttpExchange x) throws IOException {
        Store.Student s = Web.current(x);
        if (s == null) { Web.json(x, 401, Util.map("error", "not_logged_in")); return; }
        try {
            List<Object> out = new ArrayList<>();
            for (Task t : Google.pending(s)) {
                out.add(Util.map("id", t.id(), "course", t.course(), "title", t.title(),
                        "due", t.due() == null ? null : t.due().toString(),
                        "dueText", t.due() == null ? null : Util.fmt(t.due()), "link", t.link()));
            }
            Web.json(x, 200, out);
        } catch (Exception e) {
            System.err.println("[Tasks] " + e.getMessage());
            Web.json(x, 502, Util.map("error", "classroom_failed"));
        }
    }

    static void logout(HttpExchange x) throws IOException {
        Web.setCookie(x, "rb", "", 0);
        Web.json(x, 200, Util.map("ok", true));
    }

    // ---------------- Messenger webhook ----------------

    static void webhookVerify(HttpExchange x, Map<String, String> q) throws IOException {
        if ("subscribe".equals(q.get("hub.mode")) && Util.safeEquals(Config.VERIFY_TOKEN, q.get("hub.verify_token"))) {
            Web.text(x, 200, q.getOrDefault("hub.challenge", ""));
        } else {
            Web.text(x, 403, "Forbidden");
        }
    }

    static void webhookReceive(HttpExchange x) throws IOException {
        byte[] raw = x.getRequestBody().readAllBytes();
        if (!Config.FB_APP_SECRET.isEmpty()) {
            String sig = x.getRequestHeaders().getFirst("X-Hub-Signature-256");
            String expected = "sha256=" + Util.hmacHex(Config.FB_APP_SECRET, raw);
            if (!Util.safeEquals(expected, sig)) { Web.text(x, 403, "Bad signature"); return; }
        }
        Web.text(x, 200, "OK");                                // answer fast, work afterwards
        String body = new String(raw, StandardCharsets.UTF_8);
        Thread.startVirtualThread(() -> {
            Map<String, Object> root = Json.parseObject(body);
            if (!"page".equals(root.get("object"))) return;
            for (Object e : Json.asList(root.get("entry"))) {
                for (Object ev : Json.asList(Json.asObject(e).get("messaging"))) {
                    try {
                        Chat.handleEvent(Json.asObject(ev));
                    } catch (Exception ex) {
                        System.err.println("[Webhook] " + ex.getMessage());
                    }
                }
            }
        });
    }

    // ---------------- cron trigger for the pinger ----------------

    static void cron(HttpExchange x, Map<String, String> q) throws IOException {
        if (Config.CRON_SECRET.isEmpty() || !Util.safeEquals(Config.CRON_SECRET, q.get("key"))) {
            Web.text(x, 403, "Forbidden");
            return;
        }
        Thread.startVirtualThread(Reminders::run);
        Web.json(x, 200, Util.map("started", true));
    }
}
