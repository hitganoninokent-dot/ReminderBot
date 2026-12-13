package bot;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Handles everything Messenger sends to /webhook. */
final class Chat {
    private Chat() {}

    private static final Set<String> SEEN = ConcurrentHashMap.newKeySet();

    static void handleEvent(Map<String, Object> ev) {
        String psid = Json.str(Json.asObject(ev.get("sender")), "id");
        if (psid == null) return;
        Map<String, Object> msg = Json.asObject(ev.get("message"));
        if (Boolean.TRUE.equals(msg.get("is_echo"))) return;

        String mid = Json.str(msg, "mid");
        if (mid != null) {                                   // ignore Facebook retries
            if (!SEEN.add(mid)) return;
            if (SEEN.size() > 2000) SEEN.clear();
        }

        Map<String, Object> postback = Json.asObject(ev.get("postback"));

        // 1) Linking: website button -> m.me/PAGE?ref=TOKEN -> Get Started
        String ref = Json.str(Json.asObject(postback.get("referral")), "ref");
        if (ref == null) ref = Json.str(Json.asObject(ev.get("referral")), "ref");
        System.out.println("[Chat] event=" + ev.keySet() + " ref=" + (ref != null ? "yes" : "no"));
        if (ref != null) {
            Store.Student s = Store.byLink(ref);
            if (s != null) {
                connect(s, psid);
                return;
            }
        }

        // 1b) Backup linking: the student types the code shown on the dashboard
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

        // 2) Buttons and messages
        String text = Json.str(msg, "text");
        String payload = Json.str(Json.asObject(msg.get("quick_reply")), "payload");
        if (payload == null) payload = Json.str(postback, "payload");

        if ("SNOOZE_3H".equals(payload)) {
            s.snoozedUntil = System.currentTimeMillis() + 3 * 3600_000L;
            Store.save();
            Facebook.send(psid, "Okay, I'll remind you again in 3 hours \u23F0", "RESPONSE", true);
            return;
        }
        if ("STOP".equals(payload)) {
            s.remindersEnabled = false;
            Store.save();
            Facebook.send(psid, "Reminders are off. Message me \"turn on reminders\" anytime to resume.", "RESPONSE", false);
            return;
        }
        if ("WHATS_DUE".equals(payload)) text = "What's due?";
        if ("GET_STARTED".equals(payload) && text == null) text = "Hi!";
        if (text == null || text.isBlank()) return;

        Facebook.typing(psid);
        try {
            List<Task> tasks = Google.pending(s);
            if (Config.ANTHROPIC_API_KEY.isBlank()) {          // no AI key: plain replies
                simpleReply(s, psid, text, tasks);
                return;
            }
            Store.addMsg(s.id, "user", text);
            String reply = Ai.reply(s, tasks);
            Store.addMsg(s.id, "assistant", reply);
            Facebook.send(psid, reply, "RESPONSE", true);
        } catch (Google.ReauthException e) {
            Facebook.send(psid, "I lost access to your Google Classroom. Please sign in again at "
                    + Config.BASE_URL + " \uD83D\uDE4F", "RESPONSE", false);
        } catch (Exception e) {
            System.err.println("[Chat] " + e.getMessage());
            Facebook.send(psid, "Sorry, I had a hiccup. Please try again in a moment \uD83D\uDE4F", "RESPONSE", false);
        }
    }

    /** Free mode: no AI, just the task list and simple reminder commands. */
    private static void simpleReply(Store.Student s, String psid, String text, List<Task> tasks) {
        String t = text.toLowerCase();
        String reply;
        if (t.contains("turn off") || t.contains("stop") || t.contains("pause")) {
            s.remindersEnabled = false;
            Store.save();
            reply = "Reminders are off. Say \"turn on reminders\" anytime to resume.";
        } else if (t.contains("turn on") || t.contains("resume") || t.contains("start reminders")) {
            s.remindersEnabled = true;
            s.snoozedUntil = 0;
            Store.save();
            reply = "Reminders are on again \uD83D\uDE0A";
        } else if (tasks.isEmpty()) {
            reply = "You're all caught up in Google Classroom \uD83C\uDF89";
        } else {
            StringBuilder sb = new StringBuilder("Here's what's still due:\n");
            int n = 0;
            for (Task k : tasks) {
                if (++n > 8) break;
                sb.append("\u2022 ").append(Util.taskLine(k)).append('\n');
            }
            reply = sb.toString().trim();
        }
        Facebook.send(psid, reply, "RESPONSE", true);
    }

    /** Links this Messenger chat to the student and greets them. */
    private static void connect(Store.Student s, String psid) {
        Store.linkPsid(s, psid);
        Facebook.typing(psid);
        if (!s.welcomed) welcome(s);
        else Facebook.send(psid, "Welcome back, " + Util.firstName(s.name)
                + "! Ask me \"what's due?\" anytime \uD83D\uDE0A", "RESPONSE", true);
    }

    static void welcome(Store.Student s) {
        List<Task> tasks;
        try { tasks = Google.pending(s); } catch (Exception e) { tasks = List.of(); }
        String first = Util.firstName(s.name);
        String fallback = tasks.isEmpty()
                ? "Hi " + first + "! I'm " + Config.BOT_NAME + ", your study buddy \uD83D\uDC4B You're all caught up in Google Classroom. I'll let you know when something comes up!"
                : "Hi " + first + "! I'm " + Config.BOT_NAME + ", your study buddy \uD83D\uDC4B You have " + tasks.size()
                  + " pending task(s) in Google Classroom. I'll remind you before they're due!";
        String text = Ai.write(s, tasks,
                "[SYSTEM EVENT] The student just connected. Write a warm welcome: introduce yourself as " + Config.BOT_NAME
                        + ", say you'll remind them about Classroom tasks, and mention how many tasks are pending "
                        + "(and the most urgent one if any). Keep it under 3 sentences.", fallback);
        Store.addMsg(s.id, "assistant", text);
        Facebook.send(s.psid, text, "RESPONSE", true);
        s.welcomed = true;
        Store.save();
    }
}