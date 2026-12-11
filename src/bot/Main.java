package bot;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

class Main {
    private static final String GRAPH_API_VERSION = "v27.0";
    private static final DateTimeFormatter HM_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    // Maps sessionId -> student's PSID (or fbUserId if logged in via web before messaging)
    private static final Map<String, String> accountKeyBySession = new ConcurrentHashMap<>();
    // Tracks latest Messenger PSID seen on webhook so auto-reminders reach Messenger
    private static volatile String latestMessengerPsid = "";

    static void main() throws Exception {
        Map<String, String> env = loadDotEnv(Path.of(".env"));

        int port = Integer.parseInt(getEnv(env, "PORT", "8080"));
        String publicBaseUrl = getEnv(env, "PUBLIC_BASE_URL", "http://localhost:" + port);

        String googleClientId = getEnv(env, "GOOGLE_CLIENT_ID", "");
        String googleClientSecret = getEnv(env, "GOOGLE_CLIENT_SECRET", "");
        String googleRedirectUri = getEnv(
                env,
                "GOOGLE_REDIRECT_URI",
                publicBaseUrl + "/auth/google/callback"
        );

        String facebookAppId = getEnv(env, "FACEBOOK_APP_ID", "");
        String facebookAppSecret = getEnv(env, "FACEBOOK_APP_SECRET", "");
        String facebookRedirectUri = getEnv(
                env,
                "FACEBOOK_REDIRECT_URI",
                publicBaseUrl + "/auth/facebook/callback"
        );

        String messengerPageToken = getEnv(env, "MESSENGER_PAGE_ACCESS_TOKEN", "");
        String messengerVerifyToken = getEnv(env, "MESSENGER_VERIFY_TOKEN", "");

        LinkStore linkStore = new LinkStore(Path.of("student_links.json"));

        try (HttpClient httpClient = HttpClient.newHttpClient()) {
            ClassroomService classroomService = new ClassroomService(httpClient);
            ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

            // Checks every 10s so each student's exact HH:mm reminder fires automatically even with no reply
            scheduler.scheduleAtFixedRate(() -> {
                if (messengerPageToken.isBlank()) {
                    return;
                }
                LocalDate today = LocalDate.now();
                String todayStr = today.toString();
                LocalTime nowTime = LocalTime.now().withSecond(0).withNano(0);

                for (StudentLink link : linkStore.allLinks()) {
                    if (link.getGoogleAccessToken() == null || link.getGoogleAccessToken().isBlank()) {
                        continue;
                    }
                    if (todayStr.equals(link.getLastSentDate())) {
                        continue;
                    }
                    LocalTime scheduled = link.parsedReminderTime().withSecond(0).withNano(0);
                    if (!nowTime.isBefore(scheduled)) {
                        String targetPsid = link.getPsid();
                        if (targetPsid == null || targetPsid.isBlank() || targetPsid.startsWith("fb_")) {
                            targetPsid = latestMessengerPsid;
                        }
                        if (targetPsid == null || targetPsid.isBlank()) {
                            continue;
                        }
                        try {
                            System.out.println("[Exact Time Reminder] Sending to PSID " + targetPsid
                                    + " at set time " + link.getReminderTime());
                            String msg = classroomService.getNextDeadlineAfterNewestTurnedIn(
                                    link.getGoogleAccessToken(), "⏰ "
                            );
                            sendMessengerText(httpClient, messengerPageToken, targetPsid, msg);
                            linkStore.markSentToday(link.getPsid(), todayStr);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        } catch (Exception e) {
                            System.err.println("[Exact Time Reminder] Error: " + e.getMessage());
                        }
                    }
                }
            }, 5, 10, TimeUnit.SECONDS);

            HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);

            // Simple student login page: Facebook login + Google login + Reminder time
            server.createContext("/", exchange -> {
                Map<String, String> cookies = parseCookies(exchange);
                String sessionId = cookies.get("sid");
                if (sessionId == null || sessionId.isBlank()) {
                    sessionId = "sess_" + System.nanoTime();
                    exchange.getResponseHeaders().add("Set-Cookie",
                            "sid=" + urlEncode(sessionId) + "; Path=/; HttpOnly; SameSite=Lax");
                }

                String accountKey = resolveAccountKey(cookies, sessionId);
                StudentLink link = (accountKey != null) ? linkStore.get(accountKey) : null;

                boolean fbConnected = "1".equals(cookies.get("fb_ok"))
                        || (accountKey != null && !accountKey.isBlank() && !accountKey.startsWith("student_"));
                boolean googleConnected = link != null
                        && link.getGoogleAccessToken() != null
                        && !link.getGoogleAccessToken().isBlank();
                String currentTime = (link != null) ? link.getReminderTime() : "16:45";

                String savedFlag = parseQuery(exchange.getRequestURI().getRawQuery()).get("saved");
                String noticeHtml = "1".equals(savedFlag)
                        ? "<div class='notice'>Reminder time saved: <b>" + escapeHtml(currentTime) + "</b>. Your reminder will send automatically at that time even if you do not reply.</div>"
                        : "";

                String fbStatus = fbConnected
                        ? "<span class='pill ok'>Facebook Connected</span>"
                        : "<span class='pill wait'>Step 1: Log in with Facebook</span>";
                String googleStatus = googleConnected
                        ? "<span class='pill ok'>Google Classroom Connected</span>"
                        : "<span class='pill wait'>Step 2: Log in with School Google</span>";

                String html = """
                        <!doctype html>
                        <html lang="en">
                        <head>
                          <meta charset="utf-8">
                          <meta name="viewport" content="width=device-width, initial-scale=1">
                          <title>RemindBot — Student Login</title>
                          <style>
                            * { box-sizing: border-box; }
                            body { font-family: system-ui, -apple-system, sans-serif; background: #f1f5f9; color: #0f172a; margin: 0; padding: 32px 16px; }
                            .card { max-width: 480px; margin: 0 auto; background: #fff; border: 1px solid #e2e8f0; border-radius: 16px; padding: 28px; box-shadow: 0 12px 28px rgba(15, 23, 42, 0.07); }
                            h1 { margin: 0 0 6px; font-size: 22px; }
                            .sub { margin: 0 0 20px; color: #64748b; font-size: 14px; }
                            .step { border: 1px solid #e2e8f0; border-radius: 12px; padding: 16px; margin-bottom: 14px; background: #fafcff; }
                            .step-top { display: flex; justify-content: space-between; align-items: center; gap: 8px; margin-bottom: 10px; }
                            .step-title { font-weight: 600; font-size: 15px; }
                            .pill { font-size: 12px; font-weight: 600; padding: 4px 10px; border-radius: 999px; }
                            .ok { background: #dcfce7; color: #166534; }
                            .wait { background: #fef3c7; color: #92400e; }
                            .btn { display: inline-block; width: 100%%; text-align: center; padding: 11px 14px; border-radius: 10px; text-decoration: none; font-weight: 600; font-size: 14px; }
                            .btn-fb { background: #1877f2; color: #fff; }
                            .btn-fb:hover { background: #1565d8; }
                            .btn-gg { background: #1d4ed8; color: #fff; }
                            .btn-gg:hover { background: #1e40af; }
                            .time-form { display: flex; gap: 10px; margin-top: 8px; }
                            input[type="time"] { flex: 1; padding: 9px 12px; border: 1px solid #cbd5e1; border-radius: 9px; font-size: 14px; }
                            .btn-save { padding: 9px 16px; background: #0f172a; color: #fff; border: 0; border-radius: 9px; font-weight: 600; cursor: pointer; }
                            .notice { margin-bottom: 14px; padding: 11px 14px; border-radius: 10px; background: #ecfdf5; border: 1px solid #a7f3d0; color: #065f46; font-size: 13.5px; }
                          </style>
                        </head>
                        <body>
                          <div class="card">
                            <h1>Classroom Reminder Login</h1>
                            <p class="sub">Log in with Facebook and your school Google account so reminders know where to send.</p>
                            %s

                            <div class="step">
                              <div class="step-top">
                                <span class="step-title">Facebook Account</span>
                                %s
                              </div>
                              <a class="btn btn-fb" href="/auth/facebook">%s</a>
                            </div>

                            <div class="step">
                              <div class="step-top">
                                <span class="step-title">School Google Account</span>
                                %s
                              </div>
                              <a class="btn btn-gg" href="/auth/google">%s</a>
                            </div>

                            <div class="step">
                              <div class="step-top">
                                <span class="step-title">Reminder Time</span>
                              </div>
                              <form class="time-form" method="POST" action="/connect/time">
                                <input type="time" name="time" value="%s" required>
                                <button type="submit" class="btn-save">Save</button>
                              </form>
                            </div>
                          </div>
                        </body>
                        </html>
                        """.formatted(
                        noticeHtml,
                        fbStatus,
                        fbConnected ? "Reconnect Facebook" : "Continue with Facebook",
                        googleStatus,
                        googleConnected ? "Reconnect School Google" : "Continue with Google",
                        escapeHtml(currentTime)
                );

                sendText(exchange, 200, "text/html; charset=UTF-8", html);
            });

            // Start Facebook Login OAuth
            server.createContext("/auth/facebook", exchange -> {
                if (facebookAppId.isBlank()) {
                    sendText(exchange, 400, "text/plain; charset=UTF-8", "Missing FACEBOOK_APP_ID in .env");
                    return;
                }
                String sessionId = getOrCreateSession(exchange);
                String state = "fb:" + sessionId + ":" + System.nanoTime();

                String authUrl = "https://www.facebook.com/" + GRAPH_API_VERSION + "/dialog/oauth"
                        + "?client_id=" + urlEncode(facebookAppId)
                        + "&redirect_uri=" + urlEncode(facebookRedirectUri)
                        + "&state=" + urlEncode(state)
                        + "&scope=" + urlEncode("public_profile");

                exchange.getResponseHeaders().set("Location", authUrl);
                exchange.sendResponseHeaders(302, -1);
                exchange.close();
            });

            // Facebook Login OAuth callback (stateless — works across Render restarts)
            server.createContext("/auth/facebook/callback", exchange -> {
                try {
                    Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
                    String code = query.get("code");
                    String state = query.get("state");
                    String error = query.get("error");

                    if (error != null) {
                        sendText(exchange, 400, "text/plain; charset=UTF-8", "Facebook login error: " + error);
                        return;
                    }
                    if (code == null || code.isBlank()) {
                        sendText(exchange, 400, "text/plain; charset=UTF-8", "Missing Facebook authorization code");
                        return;
                    }

                    String sessionId = extractSessionFromState(state, exchange);

                    String tokenUrl = "https://graph.facebook.com/" + GRAPH_API_VERSION + "/oauth/access_token"
                            + "?client_id=" + urlEncode(facebookAppId)
                            + "&client_secret=" + urlEncode(facebookAppSecret)
                            + "&redirect_uri=" + urlEncode(facebookRedirectUri)
                            + "&code=" + urlEncode(code);

                    HttpRequest tokenReq = HttpRequest.newBuilder()
                            .uri(URI.create(tokenUrl))
                            .GET()
                            .build();
                    HttpResponse<String> tokenRes = httpClient.send(tokenReq, HttpResponse.BodyHandlers.ofString());
                    String fbUserToken = extractJsonString(tokenRes.body(), "access_token");

                    if (fbUserToken == null || fbUserToken.isBlank()) {
                        sendText(exchange, 500, "text/plain; charset=UTF-8",
                                "Failed to get Facebook token:\n" + tokenRes.body());
                        return;
                    }

                    String fbId = "fb_user";
                    HttpRequest meReq = HttpRequest.newBuilder()
                            .uri(URI.create("https://graph.facebook.com/" + GRAPH_API_VERSION
                                    + "/me?fields=id&access_token=" + urlEncode(fbUserToken)))
                            .GET()
                            .build();
                    HttpResponse<String> meRes = httpClient.send(meReq, HttpResponse.BodyHandlers.ofString());
                    String parsedId = extractJsonString(meRes.body(), "id");
                    if (parsedId != null && !parsedId.isBlank()) {
                        fbId = "fb_" + parsedId;
                    }

                    String targetKey = (!latestMessengerPsid.isBlank()) ? latestMessengerPsid : fbId;
                    accountKeyBySession.put(sessionId, targetKey);
                    linkStore.getOrCreate(targetKey);

                    exchange.getResponseHeaders().add("Set-Cookie",
                            "acct=" + urlEncode(targetKey) + "; Path=/; HttpOnly; SameSite=Lax");
                    exchange.getResponseHeaders().add("Set-Cookie",
                            "fb_ok=1; Path=/; HttpOnly; SameSite=Lax");

                    System.out.println("[Facebook Login] Session " + sessionId + " bound to " + targetKey);

                    exchange.getResponseHeaders().set("Location", "/");
                    exchange.sendResponseHeaders(302, -1);
                    exchange.close();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    sendText(exchange, 500, "text/plain; charset=UTF-8", "Interrupted: " + e.getMessage());
                } catch (Exception e) {
                    sendText(exchange, 500, "text/plain; charset=UTF-8", "Error: " + e.getMessage());
                }
            });

            // Start School Google OAuth
            server.createContext("/auth/google", exchange -> {
                if (googleClientId.isBlank()) {
                    sendText(exchange, 400, "text/plain; charset=UTF-8", "Missing GOOGLE_CLIENT_ID in .env");
                    return;
                }
                String sessionId = getOrCreateSession(exchange);
                String state = "gg:" + sessionId + ":" + System.nanoTime();

                String scope = String.join(" ",
                        "https://www.googleapis.com/auth/classroom.courses.readonly",
                        "https://www.googleapis.com/auth/classroom.coursework.me.readonly",
                        "https://www.googleapis.com/auth/classroom.student-submissions.me.readonly"
                );
                String authUrl = "https://accounts.google.com/o/oauth2/v2/auth"
                        + "?client_id=" + urlEncode(googleClientId)
                        + "&redirect_uri=" + urlEncode(googleRedirectUri)
                        + "&response_type=code"
                        + "&scope=" + urlEncode(scope)
                        + "&state=" + urlEncode(state)
                        + "&access_type=offline"
                        + "&prompt=consent";

                exchange.getResponseHeaders().set("Location", authUrl);
                exchange.sendResponseHeaders(302, -1);
                exchange.close();
            });

            // Google OAuth callback -> bind Classroom token to the student's account
            server.createContext("/auth/google/callback", exchange -> {
                try {
                    Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
                    String code = query.get("code");
                    String state = query.get("state");
                    String error = query.get("error");

                    if (error != null) {
                        sendText(exchange, 400, "text/plain; charset=UTF-8", "Google login error: " + error);
                        return;
                    }
                    if (code == null || code.isBlank()) {
                        sendText(exchange, 400, "text/plain; charset=UTF-8", "Missing Google authorization code");
                        return;
                    }

                    String sessionId = extractSessionFromState(state, exchange);

                    String tokenBody = "code=" + urlEncode(code)
                            + "&client_id=" + urlEncode(googleClientId)
                            + "&client_secret=" + urlEncode(googleClientSecret)
                            + "&redirect_uri=" + urlEncode(googleRedirectUri)
                            + "&grant_type=authorization_code";

                    HttpRequest tokenReq = HttpRequest.newBuilder()
                            .uri(URI.create("https://oauth2.googleapis.com/token"))
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            .POST(HttpRequest.BodyPublishers.ofString(tokenBody))
                            .build();

                    HttpResponse<String> tokenRes = httpClient.send(tokenReq, HttpResponse.BodyHandlers.ofString());
                    String accessToken = extractJsonString(tokenRes.body(), "access_token");
                    if (accessToken == null || accessToken.isBlank()) {
                        sendText(exchange, 500, "text/plain; charset=UTF-8",
                                "Failed to get Google access token:\n" + tokenRes.body());
                        return;
                    }

                    Map<String, String> cookies = parseCookies(exchange);
                    String accountKey = resolveAccountKey(cookies, sessionId);
                    if (accountKey == null || accountKey.isBlank()) {
                        accountKey = (!latestMessengerPsid.isBlank())
                                ? latestMessengerPsid
                                : "student_" + sessionId;
                    }
                    accountKeyBySession.put(sessionId, accountKey);
                    linkStore.saveToken(accountKey, accessToken);

                    exchange.getResponseHeaders().add("Set-Cookie",
                            "acct=" + urlEncode(accountKey) + "; Path=/; HttpOnly; SameSite=Lax");

                    System.out.println("[Google Login] Bound Classroom token to " + accountKey);

                    exchange.getResponseHeaders().set("Location", "/");
                    exchange.sendResponseHeaders(302, -1);
                    exchange.close();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    sendText(exchange, 500, "text/plain; charset=UTF-8", "Interrupted: " + e.getMessage());
                } catch (Exception e) {
                    sendText(exchange, 500, "text/plain; charset=UTF-8", "Error: " + e.getMessage());
                }
            });

            // Save reminder time from website
            server.createContext("/connect/time", exchange -> {
                try {
                    if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                        sendText(exchange, 405, "text/plain; charset=UTF-8", "Use POST");
                        return;
                    }
                    String sessionId = getOrCreateSession(exchange);
                    Map<String, String> cookies = parseCookies(exchange);
                    String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    Map<String, String> form = parseQuery(body);
                    String time = form.get("time");

                    String accountKey = resolveAccountKey(cookies, sessionId);
                    if (accountKey == null || accountKey.isBlank()) {
                        accountKey = (!latestMessengerPsid.isBlank())
                                ? latestMessengerPsid
                                : "student_" + sessionId;
                    }
                    accountKeyBySession.put(sessionId, accountKey);

                    linkStore.saveReminderTime(accountKey, time);
                    String savedTime = linkStore.getOrCreate(accountKey).getReminderTime();

                    exchange.getResponseHeaders().add("Set-Cookie",
                            "acct=" + urlEncode(accountKey) + "; Path=/; HttpOnly; SameSite=Lax");
                    System.out.println("[Time Saved] " + accountKey + " -> " + savedTime);

                    exchange.getResponseHeaders().set("Location", "/?saved=1");
                    exchange.sendResponseHeaders(302, -1);
                    exchange.close();
                } catch (Exception e) {
                    sendText(exchange, 500, "text/plain; charset=UTF-8", "Error: " + e.getMessage());
                }
            });

            // Messenger webhook
            server.createContext("/webhook", exchange -> {
                try {
                    String method = exchange.getRequestMethod();
                    if ("GET".equalsIgnoreCase(method)) {
                        Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
                        if ("subscribe".equals(query.get("hub.mode"))
                                && !messengerVerifyToken.isBlank()
                                && messengerVerifyToken.equals(query.get("hub.verify_token"))) {
                            String ch = query.get("hub.challenge");
                            sendText(exchange, 200, "text/plain; charset=UTF-8", ch == null ? "" : ch);
                        } else {
                            sendText(exchange, 403, "text/plain; charset=UTF-8", "Verification failed");
                        }
                        return;
                    }

                    if ("POST".equalsIgnoreCase(method)) {
                        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                        boolean isEcho = body.contains("\"is_echo\":true") || body.contains("\"is_echo\": true");
                        String senderId = extractSenderId(body);
                        String recipientId = extractRecipientId(body);
                        String text = extractJsonString(body, "text");

                        if (!isEcho
                                && senderId != null
                                && !senderId.isBlank()
                                && !senderId.equals(recipientId)
                                && text != null
                                && !messengerPageToken.isBlank()) {
                            latestMessengerPsid = senderId;
                            linkStore.getOrCreate(senderId);

                            String trimmed = text.trim().toLowerCase();
                            if (trimmed.equals("reminders") || trimmed.equals("reminder") || trimmed.equals("due")) {
                                StudentLink link = linkStore.get(senderId);
                                String token = (link != null && !link.getGoogleAccessToken().isBlank())
                                        ? link.getGoogleAccessToken()
                                        : findAnyLinkedGoogleToken(linkStore);
                                String reply = classroomService.getNextDeadlineAfterNewestTurnedIn(token, "");
                                sendMessengerText(httpClient, messengerPageToken, senderId, reply);
                            } else if (trimmed.equals("login") || trimmed.equals("connect") || trimmed.equals("link")) {
                                sendMessengerText(httpClient, messengerPageToken, senderId,
                                        "Log in with Facebook and Google here:\n" + publicBaseUrl + "/");
                            }
                        }

                        sendText(exchange, 200, "text/plain; charset=UTF-8", "EVENT_RECEIVED");
                        return;
                    }

                    sendText(exchange, 405, "text/plain; charset=UTF-8", "Method Not Allowed");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    sendText(exchange, 500, "text/plain; charset=UTF-8", "Interrupted: " + e.getMessage());
                } catch (Exception e) {
                    sendText(exchange, 500, "text/plain; charset=UTF-8", "Error: " + e.getMessage());
                }
            });

            server.start();
            System.out.println("Server running at " + publicBaseUrl + " (current time: " + LocalTime.now().format(HM_FORMAT) + ")");
            Thread.currentThread().join();
        }
    }

    private static String extractSessionFromState(String state, HttpExchange exchange) {
        if (state != null && (state.startsWith("fb:") || state.startsWith("gg:"))) {
            String[] parts = state.split(":");
            if (parts.length >= 2 && !parts[1].isBlank()) {
                return parts[1];
            }
        }
        return getOrCreateSession(exchange);
    }

    private static String resolveAccountKey(Map<String, String> cookies, String sessionId) {
        String inMem = accountKeyBySession.get(sessionId);
        if (inMem != null && !inMem.isBlank()) {
            return inMem;
        }
        String fromCookie = cookies.get("acct");
        if (fromCookie != null && !fromCookie.isBlank()) {
            accountKeyBySession.put(sessionId, fromCookie);
            return fromCookie;
        }
        return null;
    }

    private static String findAnyLinkedGoogleToken(LinkStore linkStore) {
        for (StudentLink s : linkStore.allLinks()) {
            if (s.getGoogleAccessToken() != null && !s.getGoogleAccessToken().isBlank()) {
                return s.getGoogleAccessToken();
            }
        }
        return "";
    }

    private static String getOrCreateSession(HttpExchange exchange) {
        Map<String, String> cookies = parseCookies(exchange);
        String sid = cookies.get("sid");
        if (sid != null && !sid.isBlank()) {
            return sid;
        }
        String newSid = "sess_" + System.nanoTime();
        exchange.getResponseHeaders().add("Set-Cookie",
                "sid=" + urlEncode(newSid) + "; Path=/; HttpOnly; SameSite=Lax");
        return newSid;
    }

    private static Map<String, String> parseCookies(HttpExchange exchange) {
        Map<String, String> map = new HashMap<>();
        String cookieHeader = exchange.getRequestHeaders().getFirst("Cookie");
        if (cookieHeader != null && !cookieHeader.isBlank()) {
            for (String part : cookieHeader.split(";")) {
                int idx = part.indexOf('=');
                if (idx > 0) {
                    String k = part.substring(0, idx).trim();
                    String v = URLDecoder.decode(part.substring(idx + 1).trim(), StandardCharsets.UTF_8);
                    map.put(k, v);
                }
            }
        }
        return map;
    }

    private static void sendMessengerText(HttpClient client, String pageToken, String psid, String text)
            throws IOException, InterruptedException {
        String safeText = text.length() > 1800 ? text.substring(0, 1799) + "…" : text;
        String payload = "{\"recipient\":{\"id\":\"" + escapeJson(psid) + "\"},"
                + "\"messaging_type\":\"RESPONSE\","
                + "\"message\":{\"text\":\"" + escapeJson(safeText) + "\"}}";
        String url = "https://graph.facebook.com/" + GRAPH_API_VERSION
                + "/me/messages?access_token=" + urlEncode(pageToken);
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();
        HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
        System.out.println("[Messenger " + res.statusCode() + "]: " + res.body());
    }

    private static Map<String, String> loadDotEnv(Path path) {
        Map<String, String> map = new HashMap<>();
        if (!Files.exists(path)) return map;
        try {
            for (String raw : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                int eq = line.indexOf('=');
                if (eq > 0) {
                    String k = line.substring(0, eq).trim();
                    String v = line.substring(eq + 1).trim();
                    if ((v.startsWith("\"") && v.endsWith("\"")) || (v.startsWith("'") && v.endsWith("'"))) {
                        v = v.substring(1, v.length() - 1);
                    }
                    map.put(k, v);
                }
            }
        } catch (IOException ignored) {}
        return map;
    }

    private static String getEnv(Map<String, String> env, String key, String fallback) {
        String s = System.getenv(key);
        if (s != null && !s.isBlank()) return s.trim();
        String f = env.get(key);
        return (f != null && !f.isBlank()) ? f.trim() : fallback;
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> params = new HashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) return params;
        for (String pair : rawQuery.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                params.put(
                        URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8)
                );
            }
        }
        return params;
    }

    private static String extractSenderId(String json) {
        Matcher m = Pattern.compile("\"sender\"\\s*:\\s*\\{\\s*\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }

    private static String extractRecipientId(String json) {
        Matcher m = Pattern.compile("\"recipient\"\\s*:\\s*\\{\\s*\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }

    private static String extractJsonString(String json, String key) {
        if (json == null) return null;
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(json);
        return m.find() ? m.group(1).replace("\\\"", "\"").replace("\\\\", "\\").replace("\\n", "\n") : null;
    }

    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String urlEncode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static void sendText(HttpExchange ex, int code, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}