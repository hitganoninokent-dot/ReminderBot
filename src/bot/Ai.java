package bot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The "talker": Claude writes friendly replies. Classroom (not the AI) decides what is pending. */
final class Ai {
    private Ai() {}

    private static final List<Object> TOOLS = Json.asList(Json.parse("""
        [
          {"name": "snooze_reminders",
           "description": "Pause automatic reminders for this student for a number of hours (e.g. 'remind me tomorrow' = 24).",
           "input_schema": {"type": "object", "properties": {"hours": {"type": "number"}}, "required": ["hours"]}},
          {"name": "set_reminders",
           "description": "Turn automatic reminders on or off when the student asks to stop or resume them.",
           "input_schema": {"type": "object", "properties": {"enabled": {"type": "boolean"}}, "required": ["enabled"]}}
        ]
        """));

    static String system(Store.Student s, List<Task> tasks) {
        StringBuilder list = new StringBuilder();
        for (Task t : tasks) list.append(Util.taskLine(t)).append('\n');
        if (tasks.isEmpty()) list.append("(none - the student is all caught up!)");
        return "You are " + Config.BOT_NAME + ", a friendly study buddy chatting with a student named "
                + Util.firstName(s.name) + " on Facebook Messenger.\n"
                + "Talk like a caring classmate, not a robot: casual, warm, short (1-3 sentences). "
                + "Match the student's language (English, Tagalog, Bisaya, or Taglish). Plain text only, no markdown. Light emoji is fine.\n"
                + "Current time (Manila): " + Util.nowManila() + ".\n"
                + "Pending Google Classroom tasks (already filtered; the student has NOT turned these in):\n" + list + "\n"
                + "Rules:\n"
                + "- ONLY mention tasks from the list above. Never invent tasks or due dates. Anything not listed is done or not required.\n"
                + "- If asked what's due, list the most urgent first, briefly.\n"
                + "- If the student asks to stop, pause or snooze reminders, or to turn them back on, use the tools.\n"
                + "- If asked about something unrelated to school, chat briefly but kindly steer back to their tasks.";
    }

    private static Map<String, Object> call(String system, List<Object> messages, boolean withTools) {
        Map<String, Object> body = Util.map("model", Config.AI_MODEL, "max_tokens", 500,
                "system", system, "messages", messages);
        if (withTools) body.put("tools", TOOLS);
        Http.Resp r = Http.postJson("https://api.anthropic.com/v1/messages", Json.stringify(body),
                "x-api-key", Config.ANTHROPIC_API_KEY, "anthropic-version", "2023-06-01");
        if (!r.ok()) throw new IllegalStateException("AI " + r.status() + ": " + r.body());
        return r.json();
    }

    private static String textOf(Map<String, Object> res) {
        StringBuilder sb = new StringBuilder();
        for (Object o : Json.asList(res.get("content"))) {
            Map<String, Object> b = Json.asObject(o);
            if ("text".equals(b.get("type"))) sb.append(Json.str(b, "text")).append('\n');
        }
        return sb.toString().trim();
    }

    private static String runTool(Store.Student s, String name, Map<String, Object> input) {
        if ("snooze_reminders".equals(name)) {
            double h = input.get("hours") instanceof Number n ? n.doubleValue() : 3;
            h = Math.min(Math.max(h, 1), 168);
            s.snoozedUntil = System.currentTimeMillis() + (long) (h * 3600_000);
            Store.save();
            return "Reminders paused for " + (long) h + " hours.";
        }
        if ("set_reminders".equals(name)) {
            s.remindersEnabled = Boolean.TRUE.equals(input.get("enabled"));
            s.snoozedUntil = 0;
            Store.save();
            return s.remindersEnabled ? "Reminders turned on." : "Reminders turned off.";
        }
        return "Unknown tool.";
    }

    /** Normal chat reply, with memory and tools. The student's new message must already be saved. */
    static String reply(Store.Student s, List<Task> tasks) {
        String system = system(s, tasks);
        List<Object> messages = new ArrayList<>();
        for (String[] m : Store.history(s.id, 16)) messages.add(Util.map("role", m[0], "content", m[1]));
        for (int i = 0; i < 3; i++) {
            Map<String, Object> res = call(system, messages, true);
            if (!"tool_use".equals(res.get("stop_reason"))) {
                String t = textOf(res);
                return t.isBlank() ? "Okay!" : t;
            }
            messages.add(Util.map("role", "assistant", "content", res.get("content")));
            List<Object> results = new ArrayList<>();
            for (Object o : Json.asList(res.get("content"))) {
                Map<String, Object> b = Json.asObject(o);
                if ("tool_use".equals(b.get("type"))) {
                    String out = runTool(s, Json.str(b, "name"), Json.asObject(b.get("input")));
                    results.add(Util.map("type", "tool_result", "tool_use_id", b.get("id"), "content", out));
                }
            }
            messages.add(Util.map("role", "user", "content", results));
        }
        return "Okay!";
    }

    /** One-off message (welcome / reminder). Falls back to plain text if the AI is down. */
    static String write(Store.Student s, List<Task> tasks, String instruction, String fallback) {
        if (Config.ANTHROPIC_API_KEY.isBlank()) return fallback;     // no AI key: plain text
        try {
            List<Object> messages = new ArrayList<>();
            messages.add(Util.map("role", "user", "content", instruction));
            String t = textOf(call(system(s, tasks), messages, false));
            return t.isBlank() ? fallback : t;
        } catch (Exception e) {
            System.err.println("[AI] " + e.getMessage());
            return fallback;
        }
    }
}