package bot;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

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

        // Testing helper: send "reset" to see the first-time welcome again
        if ("reset".equalsIgnoreCase(text.trim())) {
            s.welcomed = false;
            welcome(s);
            return;
        }

        Facebook.typing(psid);
        try {
            List<Task> tasks = Google.pending(s);
            if (Config.ANTHROPIC_API_KEY.isBlank()) {          // no AI key: simple friendly replies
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

    // ---------- free mode (no AI key): friendly rule-based replies ----------

    private static String pick(String... options) {
        return options[ThreadLocalRandom.current().nextInt(options.length)];
    }

    private static boolean has(String t, String... words) {
        for (String w : words) if (t.contains(w)) return true;
        return false;
    }

    private static void simpleReply(Store.Student s, String psid, String text, List<Task> tasks) {
        String t = text.toLowerCase().trim();
        String first = Util.firstName(s.name);
        String reply;

        if (has(t, "turn off", "stop", "pause")) {
            s.remindersEnabled = false;
            Store.save();
            reply = "Okay, reminders are off. Say \"turn on reminders\" whenever you want them back \uD83D\uDC4D";

        } else if (has(t, "turn on", "resume", "start reminders", "unpause")) {
            s.remindersEnabled = true;
            s.snoozedUntil = 0;
            Store.save();
            reply = "Reminders are back on! I've got you \uD83D\uDCAA";

        } else if (has(t, "thank", "salamat", "thx") || t.equals("ty") || t.equals("tysm")) {
            reply = pick("You're welcome, " + first + "! \uD83D\uDE0A",
                    "Anytime! Good luck with your tasks \uD83D\uDCAA",
                    "No problem! I'm here if you need me \uD83D\uDE0A",
                    "Walang anuman, " + first + "! \uD83D\uDE0A");

        } else if (t.matches("(?s)^(hi+|hello+|hey+|yo+|hola|kumusta|kamusta|musta|good (morning|afternoon|evening)|gm)\\b.*")) {
            reply = pick("Hey " + first + "! \uD83D\uDC4B Want me to check what's due?",
                    "Hi " + first + "! How's school going? Ask me \"what's due?\" anytime \uD83D\uDE0A",
                    "Hello! \uD83D\uDC4B I'm here if you want to see your tasks.");

        } else if (has(t, "how are you", "how r u", "kumusta ka", "musta ka")) {
            reply = pick("I'm good, thanks for asking! \uD83D\uDE0A How about you? Need anything for school?",
                    "Doing great! Ready to help you stay on top of your tasks \uD83D\uDCAA");

        } else if (has(t, "bye", "good night", "goodnight", "see you", "ingat")) {
            reply = pick("Bye " + first + "! Take care \uD83D\uDC4B",
                    "Goodnight! Rest well \uD83C\uDF19",
                    "See you! I'll remind you if something's coming up \uD83D\uDE0A");

        } else if (t.matches("^(ok+|okay+|k|sige|sure|got it|noted|alright|cool|nice|good)[.! ]*$")) {
            reply = pick("Sige! \uD83D\uDC4D", "Got it \uD83D\uDE0A", "Awesome! \uD83D\uDC4D");

        } else if (has(t, "who are you", "what can you do", "help", "commands")) {
            reply = "I'm " + Config.BOT_NAME + ", your study buddy \uD83D\uDCDA I check your Google Classroom and remind you "
                    + "before work is due. Ask me \"what's due?\", or say \"turn off reminders\" / \"turn on reminders\".";

        } else if (has(t, "due", "task", "pending", "assignment", "homework", "deadline", "activity",
                "todo", "to do", "gawain", "buluhaton", "ipasa", "submit")) {
            if (tasks.isEmpty()) {
                reply = "You're all caught up in Google Classroom, " + first + "! \uD83C\uDF89";
            } else {
                StringBuilder sb = new StringBuilder("Here's what's still due, " + first + ":\n");
                int n = 0;
                for (Task k : tasks) {
                    if (++n > 8) break;
                    String line = Util.taskLine(k);
                    if (line.startsWith("- ")) line = line.substring(2);
                    sb.append("\u2022 ").append(line).append('\n');
                }
                if (tasks.size() > 8) sb.append("+ ").append(tasks.size() - 8).append(" more");
                reply = sb.toString().trim();
            }

        } else {
            reply = pick("I'm still learning to chat \uD83D\uDE05 but I can show you what's due. Just ask \"what's due?\"",
                    "Hmm, I didn't catch that \uD83D\uDE05 Try asking \"what's due?\" or say \"help\".");
        }
        Facebook.send(psid, reply, "RESPONSE", true);
    }

    /** Links this Messenger chat to the student and greets them. */
    private static void connect(Store.Student s, String psid) {
        Store.linkPsid(s, psid);
        Facebook.typing(psid);
        if (!s.welcomed) welcome(s);
        else Facebook.send(psid, "Hi " + Util.firstName(s.name)
                + "! I'm connected to your Google Classroom. Ask me \"what's due?\" anytime \uD83D\uDE0A", "RESPONSE", true);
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