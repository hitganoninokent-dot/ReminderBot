package bot;

import java.util.List;
import java.util.Map;

/** Facebook login (identity) + Messenger Send API. */
final class Facebook {
    private Facebook() {}

    private static Map<String, Object> qr(String title, String payload) {
        return Util.map("content_type", "text", "title", title, "payload", payload);
    }

    static final List<Object> QUICK = List.of(
            qr("What's due? \uD83D\uDCDA", "WHATS_DUE"),
            qr("Remind me later \u23F0", "SNOOZE_3H"),
            qr("Stop reminders \uD83D\uDED1", "STOP"));

    // ---------- login ----------

    static String loginUrl(String state) {
        String base = "https://www.facebook.com/v21.0/dialog/oauth"
                + "?client_id=" + Util.urlEnc(Config.FB_APP_ID)
                + "&redirect_uri=" + Util.urlEnc(Config.BASE_URL + "/auth/facebook/callback")
                + "&state=" + Util.urlEnc(state);
        if (!Config.FB_CONFIG_ID.isBlank()) {
            // Facebook Login for Business: uses a Configuration ID instead of scope
            return base
                    + "&config_id=" + Util.urlEnc(Config.FB_CONFIG_ID)
                    + "&response_type=code"
                    + "&override_default_response_type=true";
        }
        // Regular Facebook Login
        return base + "&scope=public_profile";
    }

    static String exchangeCode(String code) {
        Http.Resp r = Http.get(Config.GRAPH + "/oauth/access_token"
                + "?client_id=" + Util.urlEnc(Config.FB_APP_ID)
                + "&client_secret=" + Util.urlEnc(Config.FB_APP_SECRET)
                + "&redirect_uri=" + Util.urlEnc(Config.BASE_URL + "/auth/facebook/callback")
                + "&code=" + Util.urlEnc(code));
        String token = Json.str(r.json(), "access_token");
        if (!r.ok() || token == null) throw new IllegalStateException("Facebook token error: " + r.body());
        return token;
    }

    static Map<String, Object> me(String accessToken) {
        Http.Resp r = Http.get(Config.GRAPH + "/me?fields=id,name&access_token=" + Util.urlEnc(accessToken));
        if (!r.ok()) throw new IllegalStateException("Facebook /me error: " + r.body());
        return r.json();
    }

    // ---------- Messenger ----------

    private static Http.Resp post(String path, Map<String, Object> body) {
        return Http.postJson(Config.GRAPH + path + "?access_token=" + Util.urlEnc(Config.PAGE_ACCESS_TOKEN),
                Json.stringify(body));
    }

    /** type = RESPONSE (answering within 24h) or UPDATE (reminders). Throws if Facebook refuses. */
    static void send(String psid, String text, String type, boolean quick) {
        Map<String, Object> msg = Util.map("text", text.length() > 1900 ? text.substring(0, 1900) : text);
        if (quick) msg.put("quick_replies", QUICK);
        Http.Resp r = post("/me/messages", Util.map("recipient", Util.map("id", psid),
                "messaging_type", type, "message", msg));
        if (!r.ok()) throw new IllegalStateException("Messenger " + r.status() + ": " + r.body());
    }

    static void typing(String psid) {
        try {
            post("/me/messages", Util.map("recipient", Util.map("id", psid), "sender_action", "typing_on"));
        } catch (Exception ignored) { }
    }

    /** Subscribes the Page to webhook events, then sets the Get Started button + greeting. Runs at startup. */
    static void setupProfile() {
        try {
            Http.Resp sub = Http.postJson(Config.GRAPH + "/me/subscribed_apps"
                    + "?subscribed_fields=" + Util.urlEnc("messages,messaging_postbacks,messaging_referrals")
                    + "&access_token=" + Util.urlEnc(Config.PAGE_ACCESS_TOKEN), "{}");
            System.out.println("[Setup] Page subscription: " + sub.status() + " " + sub.body());
        } catch (Exception e) {
            System.err.println("[Setup] Page subscription failed: " + e.getMessage());
        }
        try {
            Http.Resp r = post("/me/messenger_profile", Util.map(
                    "get_started", Util.map("payload", "GET_STARTED"),
                    "greeting", List.of(Util.map("locale", "default", "text",
                            "Hi {{user_first_name}}! I'm " + Config.BOT_NAME
                                    + ", your study buddy. Tap Get Started and I'll help you track your Google Classroom tasks."))));
            if (r.ok()) System.out.println("[Setup] Get Started button ready");
            else System.err.println("[Setup] Get Started failed: " + r.status() + " " + r.body());
        } catch (Exception e) {
            System.err.println("[Setup] Get Started failed: " + e.getMessage());
        }
    }
}