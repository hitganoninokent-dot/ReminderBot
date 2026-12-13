package bot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The "talker". Priority: free OpenAI-style provider (Groq etc.) > Gemini > Claude. Classroom decides what is pending. */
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

    private static boolean useLlm() { return !Config.LLM_API_KEY.isBlank(); }
    private static boolean useGemini() { return !useLlm() && !Config.GEMINI_API_KEY.isBlank(); }

    /** True if any AI key is configured. */
    static boolean enabled() {
        return useLlm() || !Config.GEMINI_API_KEY.isBlank() || !Config.ANTHROPIC_API_KEY.isBlank();
    }

    static String system(Store.Student s, List<Task> tasks) {
        StringBuilder list = new StringBuilder();
        for (Task t : tasks) list.append(Util.taskLine(t)).append('\n');
        if (tasks.isEmpty()) list.append("(none - the student is all caught up!)");
        boolean noTools = useLlm() || useGemini();
        return "You are " + Config.BOT_NAME + ", a friendly study buddy chatting with a student named "
                + Util.firstName(s.name) + " on Facebook Messenger.\n"
                + "Chat like a real person and a caring classmate: casual, warm, natural. Keep it VERY short, like a quick text message: "
                + "usually 1-2 short sentences, under 25 words. Ask at most one question, and don't give long suggestions or lists unless the student asks. "
                + "Reply to what the student actually said. Thanks, greetings, jokes, feelings and small talk get a normal friendly reply. "
                + "Match the student's language (English, Tagalog, Bisaya, or Taglish). Plain text only, no markdown, no bullet lists unless listing tasks. Light emoji is fine.\n"
                + "Current time (Manila): " + Util.nowManila() + ".\n"
                + "Pending Google Classroom tasks (already filtered; the student has NOT turned these in):\n" + list + "\n"
                + "Rules:\n"
                + "- Do NOT bring up tasks or deadlines unless the student asks about school, work, or deadlines, or it truly fits the conversation.\n"
                + "- ONLY mention tasks from the list above. Never invent tasks or due dates. Anything not listed is done or not required.\n"
                + "- If asked what's due, list the most urgent first, briefly.\n"
                + (noTools
                ? "- You cannot change reminder settings yourself. If asked, tell the student to type \"turn off reminders\" or \"turn on reminders\".\n"
                : "- If the student asks to stop, pause or snooze reminders, or to turn them back on, use the tools.\n")
                + "- Be kind and supportive. If the student seems stressed, encourage them.";
    }

    // ---------------- Free OpenAI-style provider (Groq, Cerebras, OpenRouter, Mistral...) ----------------

    private static String llm(String system, List<Object> history) {
        List<Object> messages = new ArrayList<>();
        messages.add(Util.map("role", "system", "content", system));
        messages.addAll(history);
        Map<String, Object> body = Util.map("model", Config.LLM_MODEL, "messages", messages,
                "max_tokens", 800, "temperature", 0.8);
        String base = Config.LLM_BASE_URL.replaceAll("/+$", "");
        Http.Resp r = Http.postJson(base + "/chat/completions", Json.stringify(body),
                "Authorization", "Bearer " + Config.LLM_API_KEY,
                "User-Agent", "study-buddy-bot/1.0");
        if (!r.ok()) throw new IllegalStateException("LLM " + r.status() + ": " + r.body());
        for (Object c : Json.asList(r.json().get("choices"))) {
            Map<String, Object> msg = Json.asObject(Json.asObject(c).get("message"));
            String t = Json.str(msg, "content");
            return t == null ? "" : t.trim();
        }
        return "";
    }

    private static String llmReply(Store.Student s, List<Task> tasks) {
        List<Object> history = new ArrayList<>();
        for (String[] m : Store.history(s.id, 16)) history.add(Util.map("role", m[0], "content", m[1]));
        String t = llm(system(s, tasks), history);
        return t.isBlank() ? "Okay!" : t;
    }

    // ---------------- Gemini (optional) ----------------

    private static String gemini(String system, List<Object> contents) {
        Map<String, Object> body = Util.map(
                "system_instruction", Util.map("parts", List.of(Util.map("text", system))),
                "contents", contents,
                "generationConfig", Util.map("maxOutputTokens", 400, "temperature", 0.8));
        Http.Resp r = Http.postJson("https://generativelanguage.googleapis.com/v1beta/models/"
                        + Config.GEMINI_MODEL + ":generateContent",
                Json.stringify(body), "x-goog-api-key", Config.GEMINI_API_KEY);
        if (!r.ok()) throw new IllegalStateException("Gemini " + r.status() + ": " + r.body());
        StringBuilder sb = new StringBuilder();
        for (Object c : Json.asList(r.json().get("candidates"))) {
            Map<String, Object> content = Json.asObject(Json.asObject(c).get("content"));
            for (Object p : Json.asList(content.get("parts"))) {
                String t = Json.str(Json.asObject(p), "text");
                if (t != null) sb.append(t);
            }
            break;
        }
        return sb.toString().trim();
    }

    private static String geminiReply(Store.Student s, List<Task> tasks) {
        List<Object> contents = new ArrayList<>();
        for (String[] m : Store.history(s.id, 16)) {
            contents.add(Util.map("role", m[0].equals("assistant") ? "model" : "user",
                    "parts", List.of(Util.map("text", m[1]))));
        }
        String t = gemini(system(s, tasks), contents);
        return t.isBlank() ? "Okay!" : t;
    }

    // ---------------- Claude (optional, paid) ----------------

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

    /** Normal chat reply, with memory. The student's new message must already be saved. */
    static String reply(Store.Student s, List<Task> tasks) {
        if (useLlm()) return llmReply(s, tasks);
        if (useGemini()) return geminiReply(s, tasks);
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

    /** One-off message (welcome / reminder). Falls back to plain text if no AI is set or it fails. */
    static String write(Store.Student s, List<Task> tasks, String instruction, String fallback) {
        if (!enabled()) return fallback;
        try {
            String t;
            if (useLlm()) {
                t = llm(system(s, tasks), List.of(Util.map("role", "user", "content", instruction)));
            } else if (useGemini()) {
                List<Object> contents = List.of(Util.map("role", "user",
                        "parts", List.of(Util.map("text", instruction))));
                t = gemini(system(s, tasks), contents);
            } else {
                List<Object> messages = new ArrayList<>();
                messages.add(Util.map("role", "user", "content", instruction));
                t = textOf(call(system(s, tasks), messages, false));
            }
            return t.isBlank() ? fallback : t;
        } catch (Exception e) {
            System.err.println("[AI] " + e.getMessage());
            return fallback;
        }
    }
}