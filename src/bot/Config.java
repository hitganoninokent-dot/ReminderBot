package bot;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

final class Config {
    private Config() {}

    /** Values from a local ".env" file (real environment variables always win). */
    private static final Map<String, String> DOTENV = loadDotenv();

    private static Map<String, String> loadDotenv() {
        Map<String, String> m = new HashMap<>();
        // ".env.local" is read second, so its values override ".env" (use it for local testing)
        for (String name : new String[]{".env", ".env.local"}) {
            Path p = Path.of(name);
            if (!Files.isRegularFile(p)) continue;
            try {
                for (String raw : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                    String line = raw.strip();
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    if (line.startsWith("export ")) line = line.substring(7).strip();
                    int i = line.indexOf('=');
                    if (i < 1) continue;
                    String k = line.substring(0, i).strip();
                    String v = line.substring(i + 1).strip();
                    if (v.length() >= 2 && ((v.startsWith("\"") && v.endsWith("\""))
                            || (v.startsWith("'") && v.endsWith("'")))) {
                        v = v.substring(1, v.length() - 1);
                    }
                    m.put(k, v);
                }
                System.out.println("[Config] loaded " + name);
            } catch (IOException e) {
                System.err.println("[Config] could not read " + name + ": " + e.getMessage());
            }
        }
        return m;
    }

    /** First non-blank value among the given names (environment first, then .env), else the fallback. */
    static String envAny(String fallback, String... keys) {
        for (String key : keys) {
            String v = System.getenv(key);
            if (v == null || v.isBlank()) v = DOTENV.get(key);
            if (v != null && !v.isBlank()) return v.trim();
        }
        return fallback;
    }

    static String env(String key, String fallback) {
        return envAny(fallback, key);
    }

    /** Accepts a page username, a numeric id, or a full facebook.com / m.me link. */
    private static String pageName(String v) {
        if (v.isEmpty()) return v;
        int q = v.indexOf("id=");
        if (v.contains("profile.php") && q >= 0) return v.substring(q + 3).replaceAll("[^0-9].*$", "");
        if (!v.contains("/")) return v;
        String s = v.replaceAll("[?#].*$", "").replaceAll("/+$", "");
        return s.substring(s.lastIndexOf('/') + 1);
    }

    static final String PORT = env("PORT", "10000");
    static final String BASE_URL = envAny("http://localhost:10000", "BASE_URL", "PUBLIC_BASE_URL").replaceAll("/+$", "");
    static final String SESSION_SECRET = env("SESSION_SECRET", "change-me-please");
    static final boolean SECURE = BASE_URL.startsWith("https");

    static final String GOOGLE_CLIENT_ID = env("GOOGLE_CLIENT_ID", "");
    static final String GOOGLE_CLIENT_SECRET = env("GOOGLE_CLIENT_SECRET", "");
    static final String GOOGLE_REDIRECT = envAny(BASE_URL + "/auth/google/callback", "GOOGLE_REDIRECT_URI");

    /** Only Google accounts on this school domain may sign in. */
    static final String ALLOWED_DOMAIN = env("ALLOWED_DOMAIN", "smctagum.edu.ph").toLowerCase().replaceAll("^@", "");

    static final String FB_APP_ID = envAny("", "FB_APP_ID", "FACEBOOK_APP_ID");
    static final String FB_APP_SECRET = envAny("", "FB_APP_SECRET", "FACEBOOK_APP_SECRET");
    static final String FB_REDIRECT = envAny(BASE_URL + "/auth/facebook/callback", "FACEBOOK_REDIRECT_URI");
    static final String FB_CONFIG_ID = env("FB_CONFIG_ID", "");
    static final String FB_PAGE = pageName(envAny("", "FB_PAGE", "MESSENGER_PAGE_URL"));
    static final String PAGE_ACCESS_TOKEN = envAny("", "PAGE_ACCESS_TOKEN", "MESSENGER_PAGE_ACCESS_TOKEN");
    static final String VERIFY_TOKEN = envAny("reminderbot_verify", "VERIFY_TOKEN", "MESSENGER_VERIFY_TOKEN");
    static final String GRAPH = "https://graph.facebook.com/v21.0";

    static final String LLM_API_KEY = env("LLM_API_KEY", "");
    static final String LLM_BASE_URL = env("LLM_BASE_URL", "https://api.groq.com/openai/v1");
    static final String LLM_MODEL = env("LLM_MODEL", "llama-3.3-70b-versatile");

    static final String GEMINI_API_KEY = env("GEMINI_API_KEY", "");
    static final String GEMINI_MODEL = env("GEMINI_MODEL", "gemini-flash-lite-latest");

    static final String ANTHROPIC_API_KEY = env("ANTHROPIC_API_KEY", "");
    static final String AI_MODEL = env("AI_MODEL", "claude-haiku-5-5");
    static final String BOT_NAME = env("BOT_NAME", "Remi");

    static final String CRON_SECRET = env("CRON_SECRET", "");

    static final String SUPABASE_URL = env("SUPABASE_URL", "").replaceAll("/+$", "");
    static final String SUPABASE_KEY = env("SUPABASE_KEY", "");
}
