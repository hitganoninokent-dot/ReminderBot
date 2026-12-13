package bot;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class Chat {
    private Chat() {}

    private static final Set<String> SEEN = ConcurrentHashMap.newKeySet();

    static void handleEvent(Map<String, Object> ev) {
        String psid = Json.str(Json.asObject(ev.get("sender")), "id");
        if (psid == null) return;
        Map<String, Object> msg = Json.asObject(ev.get("message"));
        if (Boolean.TRUE.equals(msg.get("is_echo"))) return;

        String mid = Json.str(msg, "mid");
        if (mid != null) {
            if (!SEEN.add(mid)) return;
            if (SEEN.size() > 2000) SEEN.clear();
        }

        Map<String, Object> postback = Json.asObject(ev.get("postback"));

        String ref = Json.str(Json.asObject(postback.get("referral")), "ref");
        if (ref == null) ref = Json.str(Json.asObject(ev.get("referral")), "ref");
        System.out.println("[Chat] event=" + ev.keySet() + " ref=" + (ref != null ? "yes" : "no")
                + " ai=" + Ai.enabled());
        if (ref != null) {
            Store.Student s = Store.byLink(ref);
            if (s != null) {
                connect(s, psid);
                return;
            }
        }

        String typed = Json.str(msg, "text");
        if (typed != null && Store.byPsid(psid) == null) {
            Store.Student s = Store.byLink(typed.trim().replaceFirst("(?i)^link\\s+", ""));
            if (s != null) {
                connect(s, psid);
                return;
            }
        }

        Store.Student s = Store.byPsid(psid);
        if (s == null) {
            Facebook.send(psid, "Hi! I don't know you yet. Please sign in at " + Config.BASE_URL
                    + ", then either tap \"Open Messenger\" or send me the link code shown on your dashboard \uD83D\uDE42", "RESPONSE", false);
            return;
        }

        String text = Json.str(msg, "text");
        String payload = Json.str(Json.asObject(msg.get("quick_reply")), "payload");
        if (payload == null) payload = Json.str(postback, "payload");

        if ("SNOOZE_3H".equals(payload)) {
            s.snoozedUntil = System.currentTimeMillis() + 3 * 3600_000L;
            Store.save();
            Facebook.send(psid, Util.bisaya(s)
                    ? "Sige, ipa-remind tika pag-usab pagka-3 ka oras \u23F0"
                    : "Okay, I'll remind you again in 3 hours \u23F0", "RESPONSE", true);
            return;
        }
        if ("STOP".equals(payload)) {
            s.remindersEnabled = false;
            Store.save();
            Facebook.send(psid, Util.bisaya(s)
                    ? "Gi-off nako ang reminders. I-chat lang ko og \"turn on reminders\" bisan kanus-a kung gusto nimo pagbalik."
                    : "Reminders are off. Message me \"turn on reminders\" anytime to resume.", "RESPONSE", false);
            return;
        }
        if ("WHATS_DUE".equals(payload)) text = "What's due?";
        if ("GET_STARTED".equals(payload) && text == null) text = "Hi!";
        if (text == null || text.isBlank()) return;

        if ("reset".equalsIgnoreCase(text.trim())) {
            s.welcomed = false;
            welcome(s);
            return;
        }

        Facebook.typing(psid);
        try {
            if (reminderCommand(s, psid, text)) return;

            if (!Ai.enabled()) {
                Facebook.send(psid, Util.bisaya(s)
                            ? "Wala pa gyud akoy chat brain. Palihog pangutana sa admin nga mo-add og AI key \uD83D\uDE4F"
                            : "My chat brain isn't set up yet. Please ask the admin to add the AI key \uD83D\uDE4F", "RESPONSE", false);
                return;
            }

            List<Task> tasks = Google.pending(s);
            Store.addMsg(s.id, "user", text);

            String reply = null;
            for (int attempt = 1; attempt <= 2 && reply == null; attempt++) {
                try {
                    reply = Ai.reply(s, tasks);
                } catch (Exception aiError) {
                    System.err.println("[Chat] AI failed (try " + attempt + "): " + aiError.getMessage());
                    if (attempt == 1) {
                        try { Thread.sleep(1500); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
                    }
                }
            }
            if (reply == null) {
                Facebook.send(psid, Util.bisaya(s)
                            ? "Sorry, medyo busy ko karon \uD83D\uDE05 Sulayi pag-usab unya, ha?"
                            : "Sorry, medyo busy ko karon \uD83D\uDE05 Try again in a moment, ha?", "RESPONSE", false);
                return;
            }
            Store.addMsg(s.id, "assistant", reply);
            Facebook.send(psid, reply, "RESPONSE", true);
        } catch (Google.ReauthException e) {
            Facebook.send(psid, Util.bisaya(s)
                    ? "Wala na nako makuha ang imong Google Classroom. Palihog sign in pag-usab sa "
                      + Config.BASE_URL + " \uD83D\uDE4F"
                    : "I lost access to your Google Classroom. Please sign in again at "
                      + Config.BASE_URL + " \uD83D\uDE4F", "RESPONSE", false);
        } catch (Exception e) {
            System.err.println("[Chat] " + e.getMessage());
            Facebook.send(psid, Util.bisaya(s)
                            ? "Sorry, naay naabot nga sayup. Palihog sulayi pag-usab unya \uD83D\uDE4F"
                            : "Sorry, I had a hiccup. Please try again in a moment \uD83D\uDE4F", "RESPONSE", false);
        }
    }

    private static boolean has(String t, String... words) {
        for (String w : words) if (t.contains(w)) return true;
        return false;
    }

    private static boolean reminderCommand(Store.Student s, String psid, String text) {
        String t = text.toLowerCase();
        if (has(t, "turn off reminder", "stop reminder", "pause reminder", "no more reminder", "disable reminder")) {
            s.remindersEnabled = false;
            Store.save();
            Facebook.send(psid, Util.bisaya(s)
                    ? "Sige, off na ang reminders. I-chat lang ko og \"turn on reminders\" kung gusto nimo ibalik \uD83D\uDC4D"
                    : "Okay, reminders are off. Say \"turn on reminders\" whenever you want them back \uD83D\uDC4D", "RESPONSE", true);
            return true;
        }
        if (has(t, "turn on reminder", "resume reminder", "start reminder", "enable reminder")) {
            s.remindersEnabled = true;
            s.snoozedUntil = 0;
            Store.save();
            Facebook.send(psid, Util.bisaya(s)
                    ? "Balik na ang reminders! Ako nang bantayan \uD83D\uDCAA"
                    : "Reminders are back on! I've got you \uD83D\uDCAA", "RESPONSE", true);
            return true;
        }
        return false;
    }

    private static void connect(Store.Student s, String psid) {
        Store.linkPsid(s, psid);
        Facebook.typing(psid);
        if (!s.welcomed) welcome(s);
        else {
            String first = Util.firstName(s.name);
            Facebook.send(psid, Util.bisaya(s)
                    ? "Hi " + first + "! Naka-connect na ko sa imong Google Classroom. I-pangutana nako og \"unsa ang due?\" bisan kanus-a \uD83D\uDE0A"
                    : "Hi " + first + "! I'm connected to your Google Classroom. Ask me \"what's due?\" anytime \uD83D\uDE0A",
                    "RESPONSE", true);
        }
    }

    static void welcome(Store.Student s) {
        List<Task> tasks;
        try { tasks = Google.pending(s); } catch (Exception e) { tasks = List.of(); }
        String first = Util.firstName(s.name);
        boolean bi = Util.bisaya(s);
        String fallback;
        if (bi) {
            fallback = tasks.isEmpty()
                    ? "Hi " + first + "! Ako si " + Config.BOT_NAME + ", imong study buddy \uD83D\uDC4B Wala ka'y pending sa Google Classroom karon. I-notify tika kung naay moabot!"
                    : "Hi " + first + "! Ako si " + Config.BOT_NAME + ", imong study buddy \uD83D\uDC4B Naa ka'y " + tasks.size()
                      + " ka pending task sa Google Classroom. I-remind tika sa una pa niana!";
        } else {
            fallback = tasks.isEmpty()
                    ? "Hi " + first + "! I'm " + Config.BOT_NAME + ", your study buddy \uD83D\uDC4B You're all caught up in Google Classroom. I'll let you know when something comes up!"
                    : "Hi " + first + "! I'm " + Config.BOT_NAME + ", your study buddy \uD83D\uDC4B You have " + tasks.size()
                      + " pending task(s) in Google Classroom. I'll remind you before they're due!";
        }
        String text = Ai.write(s, tasks,
                "[SYSTEM EVENT] The student just connected. Write a warm welcome: introduce yourself as " + Config.BOT_NAME
                        + ", say you'll remind them about Classroom tasks, and mention how many tasks are pending "
                        + "(and the most urgent one if any). Keep it under 3 sentences."
                        + (bi ? " Write the whole welcome in Bisaya (Cebuano)." : ""), fallback);
        Store.addMsg(s.id, "assistant", text);
        Facebook.send(s.psid, text, "RESPONSE", true);
        s.welcomed = true;
        Store.save();
    }
}
