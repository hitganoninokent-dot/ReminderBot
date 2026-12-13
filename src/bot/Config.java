package bot;

/** All settings come from Environment Variables (set them in Render). */
final class Config {
    private Config() {}

    static String env(String key, String fallback) {
        String v = System.getenv(key);
        return (v == null || v.isBlank()) ? fallback : v.trim();
    }

    static final String PORT = env("PORT", "10000");
    static final String BASE_URL = env("BASE_URL", "http://localhost:10000").replaceAll("/+$", "");
    static final String SESSION_SECRET = env("SESSION_SECRET", "change-me-please");
    static final boolean SECURE = BASE_URL.startsWith("https");

    static final String GOOGLE_CLIENT_ID = env("GOOGLE_CLIENT_ID", "");
    static final String GOOGLE_CLIENT_SECRET = env("GOOGLE_CLIENT_SECRET", "");

    static final String FB_APP_ID = env("FB_APP_ID", "");
    static final String FB_APP_SECRET = env("FB_APP_SECRET", "");
    static final String FB_CONFIG_ID = env("FB_CONFIG_ID", "");
    static final String FB_PAGE = env("FB_PAGE", "");              // Page username or Page ID for m.me link
    static final String PAGE_ACCESS_TOKEN = env("PAGE_ACCESS_TOKEN", "");
    static final String VERIFY_TOKEN = env("VERIFY_TOKEN", "reminderbot_verify");
    static final String GRAPH = "https://graph.facebook.com/v21.0";

    // Free chat AI (Groq by default). Works with any OpenAI-style provider.
    static final String LLM_API_KEY = env("LLM_API_KEY", "");
    static final String LLM_BASE_URL = env("LLM_BASE_URL", "https://api.groq.com/openai/v1");
    static final String LLM_MODEL = env("LLM_MODEL", "llama-3.3-70b-versatile");

    // Optional: Google Gemini (only used if LLM_API_KEY is empty)
    static final String GEMINI_API_KEY = env("GEMINI_API_KEY", "");
    static final String GEMINI_MODEL = env("GEMINI_MODEL", "gemini-flash-lite-latest");

    // Optional: Claude (paid, only used if no other AI key is set)
    static final String ANTHROPIC_API_KEY = env("ANTHROPIC_API_KEY", "");
    static final String AI_MODEL = env("AI_MODEL", "claude-haiku-5-5");
    static final String BOT_NAME = env("BOT_NAME", "Remi");

    static final String CRON_SECRET = env("CRON_SECRET", "");

    // Optional free database (Supabase). If empty, data is saved to data.json (lost on redeploy).
    static final String SUPABASE_URL = env("SUPABASE_URL", "").replaceAll("/+$", "");
    static final String SUPABASE_KEY = env("SUPABASE_KEY", "");
}