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

public class Main {
    public static final String GRAPH_API_VERSION = "v27.0";
    public static final DateTimeFormatter HM_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private static final Map<String, String> accountKeyBySession = new ConcurrentHashMap<>();
    private static volatile String latestMessengerPsid = "";

    public static void main(String[] args) throws Exception {
        Map<String, String> env = loadDotEnv(Path.of(".env"));

        int port = Integer.parseInt(getEnv(env, "PORT", "8080"));
        String publicBaseUrl = trimTrailingSlash(getEnv(env, "PUBLIC_BASE_URL", "http://localhost:" + port));

        String googleClientId = getEnv(env, "GOOGLE_CLIENT_ID", "");
        String googleClientSecret = getEnv(env, "GOOGLE_CLIENT_SECRET", "");
        String googleRedirectUri = getEnv(env, "GOOGLE_REDIRECT_URI", publicBaseUrl + "/auth/google/callback");

        String messengerPageId = getEnv(env, "MESSENGER_PAGE_ID", "");
        String messengerPageUsername = getEnv(env, "MESSENGER_PAGE_USERNAME", "");
        String messengerPageToken = getEnv(env, "MESSENGER_PAGE_ACCESS_TOKEN", "");
        String messengerVerifyToken = getEnv(env, "MESSENGER_VERIFY_TOKEN", "");

        String messengerChatUrl = buildMessengerChatUrl(messengerPageUsername, messengerPageId);

        LinkStore linkStore = new LinkStore(Path.of("student_links.json"));

        try (HttpClient httpClient = HttpClient.newHttpClient()) {
            ClassroomService classroomService = new ClassroomService(httpClient);
            ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

            scheduler.scheduleAtFixedRate(() -> {
                if (messengerPageToken.isBlank()) {
                    return;
                }
                LocalDate today = LocalDate.now();
                String todayStr = today.toString();
                LocalTime nowTime = LocalTime.now().withSecond(0).withNano(0);

                for (StudentLink link : linkStore.allLinks()) {
                    if (link.getGoogleAccessToken().isBlank()) {
                        continue;
                    }
                    if (todayStr.equals(link.getLastSentDate())) {
                        continue;
                    }
                    LocalTime scheduled = link.parsedReminderTime().withSecond(0).withNano(0);
                    if (!nowTime.isBefore(scheduled)) {
                        String targetPsid = link.getPsid();
                        if (targetPsid.isBlank() || targetPsid.startsWith("student_") || targetPsid.startsWith("fb_")) {
                            targetPsid = latestMessengerPsid;
                        }
                        if (targetPsid == null || targetPsid.isBlank()) {
                            continue;
                        }
                        try {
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

            // 1) WELCOME PAGE FIRST (no login UI yet; click Start -> /login)
            server.createContext("/", exchange -> {
                if (!"/".equals(exchange.getRequestURI().getPath())) {
                    sendText(exchange, 404, "text/plain; charset=UTF-8", "Not Found");
                    return;
                }
                getOrCreateSession(exchange);

                String html = """
                        <!doctype html>
                        <html lang="en">
                        <head>
                          <meta charset="utf-8">
                          <meta name="viewport" content="width=device-width, initial-scale=1">
                          <title>RemindBot — Welcome</title>
                          <style>
                            * { box-sizing: border-box; }
                            body { font-family: system-ui, -apple-system, sans-serif; background: #0f172a; color: #f8fafc; margin: 0; min-height: 100vh; display: flex; align-items: center; justify-content: center; padding: 20px; }
                            .hero { max-width: 520px; width: 100%%; background: #1e293b; border: 1px solid #334155; border-radius: 18px; padding: 34px 28px; box-shadow: 0 20px 45px rgba(0, 0, 0, 0.35); text-align: center; }
                            .badge { display: inline-block; background: rgba(59, 130, 246, 0.18); color: #93c5fd; font-weight: 600; font-size: 12px; padding: 5px 12px; border-radius: 999px; margin-bottom: 14px; }
                            h1 { margin: 0 0 10px; font-size: 28px; line-height: 1.2; }
                            p { margin: 0 0 24px; color: #cbd5e1; font-size: 15px; line-height: 1.55; }
                            .start-btn { display: inline-block; width: 100%%; padding: 14px 18px; border-radius: 12px; background: #2563eb; color: #fff; text-decoration: none; font-weight: 700; font-size: 16px; }
                            .start-btn:hover { background: #1d4ed8; }
                          </style>
                        </head>
                        <body>
                          <div class="hero">
                            <span class="badge">Google Classroom + Messenger Bot</span>
                            <h1>Welcome to RemindBot</h1>
                            <p>Stay on top of upcoming school deadlines without missing a task. Click Start to connect Facebook Messenger first, link your Google Classroom account, and chat with your bot.</p>
                            <a class="start-btn" href="/start">Start</a>
                          </div>
                        </body>
                        </html>
                        """;
                sendText(exchange, 200, "text/html; charset=UTF-8", html);
            });

            // Redirects Start -> /login
            server.createContext("/start", exchange -> {
                getOrCreateSession(exchange);
                exchange.getResponseHeaders().set("Location", "/login");
                exchange.sendResponseHeaders(302, -1);
                exchange.close();
            });

            // Marks Facebook Messenger step connected and opens Messenger bot chat directly
            server.createContext("/messenger/connect", exchange -> {
                String sessionId = getOrCreateSession(exchange);
                Map<String, String> cookies = parseCookies(exchange);
                String accountKey = resolveAccountKey(cookies, sessionId, linkStore);
                if (accountKey == null || accountKey.isBlank()) {
                    accountKey = (!latestMessengerPsid.isBlank()) ? latestMessengerPsid : "student_" + sessionId;
                }
                accountKeyBySession.put(sessionId, accountKey);
                linkStore.markMessengerConnected(accountKey, latestMessengerPsid);

                exchange.getResponseHeaders().add("Set-Cookie",
                        "acct=" + urlEncode(accountKey) + "; Path=/; HttpOnly; SameSite=Lax");
                exchange.getResponseHeaders().add("Set-Cookie",
                        "msgr_ok=1; Path=/; HttpOnly; SameSite=Lax");

                String redirectTarget = messengerChatUrl.isBlank() ? "/login?msgr=1" : messengerChatUrl;
                exchange.getResponseHeaders().set("Location", redirectTarget);
                exchange.sendResponseHeaders(302, -1);
                exchange.close();
            });

            // 2) LOGIN & SETUP PAGE: Step 1 Facebook Messenger first -> Step 2 Google Classroom -> Reminder Time + In-Page Bot Chat
            server.createContext("/login", exchange -> {
                String sessionId = getOrCreateSession(exchange);
                Map<String, String> cookies = parseCookies(exchange);
                String accountKey = resolveAccountKey(cookies, sessionId, linkStore);
                StudentLink link = (accountKey != null) ? linkStore.get(accountKey) : null;

                boolean messengerConnected = "1".equals(cookies.get("msgr_ok"))
                        || (link != null && link.isMessengerConnected())
                        || !latestMessengerPsid.isBlank();
                boolean googleConnected = link != null && !link.getGoogleAccessToken().isBlank();
                String currentTime = (link != null) ? link.getReminderTime() : "16:45";

                Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
                String notice = "";
                if ("1".equals(query.get("saved"))) {
                    notice = "<div class='notice'>Reminder time saved: <b>" + escapeHtml(currentTime) + "</b>.</div>";
                } else if ("1".equals(query.get("google_ok"))) {
                    notice = "<div class='notice'>Google Classroom connected! You can now chat with the bot below or set your daily reminder time.</div>";
                }

                String msgrPill = messengerConnected
                        ? "<span class='pill ok'>Step 1 Done: Messenger Connected</span>"
                        : "<span class='pill wait'>Step 1: Connect Facebook Messenger First</span>";

                String googlePill = !messengerConnected
                        ? "<span class='pill lock'>Step 2: Complete Step 1 First</span>"
                        : (googleConnected
                           ? "<span class='pill ok'>Step 2 Done: Google Connected</span>"
                           : "<span class='pill wait'>Step 2: Connect Google Account</span>");

                String msgrActionHtml;
                if (!messengerChatUrl.isBlank()) {
                    msgrActionHtml = "<a class='btn btn-fb' href='/messenger/connect' target='_blank' rel='noopener'>"
                            + (messengerConnected ? "Open Messenger Bot Chat Again" : "1. Connect & Open Facebook Messenger")
                            + "</a>"
                            + "<div class='hint'>Opens your bot chat directly on Messenger so your bot thread is ready.</div>";
                } else {
                    msgrActionHtml = "<a class='btn btn-fb' href='/messenger/connect'>"
                            + (messengerConnected ? "Messenger Step Connected" : "1. Confirm Facebook Messenger Step")
                            + "</a>"
                            + "<div class='hint'>Set <code>MESSENGER_PAGE_ID</code> or <code>MESSENGER_PAGE_USERNAME</code> in <code>.env</code> for direct <code>m.me</code> chat links.</div>";
                }

                String googleActionHtml;
                if (!messengerConnected) {
                    googleActionHtml = "<button type='button' class='btn btn-disabled' disabled>2. Connect Google Account (After Messenger)</button>"
                            + "<div class='hint'>Connect Facebook Messenger first, then link your school Google Classroom account here.</div>";
                } else {
                    googleActionHtml = "<a class='btn btn-gg' href='/auth/google'>"
                            + (googleConnected ? "Reconnect School Google Account" : "2. Continue with School Google")
                            + "</a>";
                }

                String html = """
                        <!doctype html>
                        <html lang="en">
                        <head>
                          <meta charset="utf-8">
                          <meta name="viewport" content="width=device-width, initial-scale=1">
                          <title>RemindBot — Account Setup & Chat</title>
                          <style>
                            * { box-sizing: border-box; }
                            body { font-family: system-ui, -apple-system, sans-serif; background: #f1f5f9; color: #0f172a; margin: 0; padding: 28px 16px; }
                            .wrap { max-width: 560px; margin: 0 auto; }
                            .card { background: #fff; border: 1px solid #e2e8f0; border-radius: 16px; padding: 24px; box-shadow: 0 10px 25px rgba(15, 23, 42, 0.06); margin-bottom: 18px; }
                            h1 { margin: 0 0 6px; font-size: 22px; }
                            h2 { margin: 0 0 10px; font-size: 17px; }
                            .sub { margin: 0 0 18px; color: #64748b; font-size: 14px; }
                            .step { border: 1px solid #e2e8f0; border-radius: 12px; padding: 15px; margin-bottom: 14px; background: #f8fafc; }
                            .step-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; margin-bottom: 10px; flex-wrap: wrap; }
                            .step-title { font-weight: 700; font-size: 15px; }
                            .pill { font-size: 12px; font-weight: 700; padding: 4px 10px; border-radius: 999px; }
                            .ok { background: #dcfce7; color: #166534; }
                            .wait { background: #fef3c7; color: #92400e; }
                            .lock { background: #e2e8f0; color: #475569; }
                            .btn { display: inline-block; width: 100%%; text-align: center; padding: 11px 14px; border-radius: 10px; text-decoration: none; font-weight: 700; font-size: 14px; border: 0; }
                            .btn-fb { background: #1877f2; color: #fff; }
                            .btn-fb:hover { background: #1565d8; }
                            .btn-gg { background: #1d4ed8; color: #fff; }
                            .btn-gg:hover { background: #1e40af; }
                            .btn-disabled { background: #cbd5e1; color: #64748b; cursor: not-allowed; }
                            .hint { margin-top: 8px; font-size: 12.5px; color: #64748b; }
                            .time-form { display: flex; gap: 10px; margin-top: 6px; }
                            input[type="time"] { flex: 1; padding: 9px 12px; border: 1px solid #cbd5e1; border-radius: 9px; font-size: 14px; }
                            .btn-save { padding: 9px 16px; background: #0f172a; color: #fff; border: 0; border-radius: 9px; font-weight: 700; cursor: pointer; }
                            .notice { margin-bottom: 14px; padding: 11px 14px; border-radius: 10px; background: #ecfdf5; border: 1px solid #a7f3d0; color: #065f46; font-size: 13.5px; }
                            .chat-box { border: 1px solid #e2e8f0; border-radius: 12px; background: #f8fafc; padding: 12px; height: 220px; overflow-y: auto; display: flex; flex-direction: column; gap: 8px; margin-bottom: 10px; }
                            .msg { max-width: 85%%; padding: 9px 12px; border-radius: 12px; font-size: 13.5px; white-space: pre-line; line-height: 1.4; }
                            .msg-bot { background: #e2e8f0; color: #0f172a; align-self: flex-start; }
                            .msg-user { background: #2563eb; color: #fff; align-self: flex-end; }
                            .chat-form { display: flex; gap: 8px; }
                            input[type="text"] { flex: 1; padding: 10px 12px; border: 1px solid #cbd5e1; border-radius: 9px; font-size: 14px; }
                          </style>
                        </head>
                        <body>
                          <div class="wrap">
                            <div class="card">
                              <h1>Connect Your Accounts</h1>
                              <p class="sub">First connect Facebook Messenger, then connect your school Google Classroom account.</p>
                              %s

                              <div class="step">
                                <div class="step-head">
                                  <span class="step-title">1. Facebook Messenger</span>
                                  %s
                                </div>
                                %s
                              </div>

                              <div class="step">
                                <div class="step-head">
                                  <span class="step-title">2. School Google Account</span>
                                  %s
                                </div>
                                %s
                              </div>

                              <div class="step">
                                <div class="step-head">
                                  <span class="step-title">3. Daily Reminder Time</span>
                                </div>
                                <form class="time-form" method="POST" action="/connect/time">
                                  <input type="time" name="time" value="%s" required>
                                  <button type="submit" class="btn-save">Save Time</button>
                                </form>
                              </div>
                            </div>

                            <div class="card">
                              <h2>Chat With RemindBot Here (No Messenger Needed)</h2>
                              <p class="sub">Ask for <b>due</b> or <b>reminders</b> right in this browser window.</p>
                              <div id="chatBox" class="chat-box">
                                <div class="msg msg-bot">Hi! Once your Google Classroom account is linked above, type "due" or "reminders" to see your next deadline right here.</div>
                              </div>
                              <form id="chatForm" class="chat-form">
                                <input id="chatInput" type="text" placeholder="Type 'due' or 'reminders'..." autocomplete="off" required>
                                <button type="submit" class="btn-save">Send</button>
                              </form>
                            </div>
                          </div>

                          <script>
                            const chatForm = document.getElementById('chatForm');
                            const chatInput = document.getElementById('chatInput');
                            const chatBox = document.getElementById('chatBox');

                            function appendMsg(text, who) {
                              const div = document.createElement('div');
                              div.className = 'msg ' + (who === 'user' ? 'msg-user' : 'msg-bot');
                              div.textContent = text;
                              chatBox.appendChild(div);
                              chatBox.scrollTop = chatBox.scrollHeight;
                            }

                            chatForm.addEventListener('submit', async (e) => {
                              e.preventDefault();
                              const text = chatInput.value.trim();
                              if (!text) return;
                              appendMsg(text, 'user');
                              chatInput.value = '';
                              try {
                                const res = await fetch('/api/chat', {
                                  method: 'POST',
                                  headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
                                  body: 'message=' + encodeURIComponent(text)
                                });
                                const data = await res.json();
                                appendMsg(data.reply || 'No reply received.', 'bot');
                              } catch (err) {
                                appendMsg('Could not reach the bot server.', 'bot');
                              }
                            });
                          </script>
                        </body>
                        </html>
                        """.formatted(
                        notice,
                        msgrPill,
                        msgrActionHtml,
                        googlePill,
                        googleActionHtml,
                        escapeHtml(currentTime)
                );

                sendText(exchange, 200, "text/html; charset=UTF-8", html);
            });

            // Start Google OAuth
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

            // Google OAuth callback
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
                    String accountKey = resolveAccountKey(cookies, sessionId, linkStore);
                    if (accountKey == null || accountKey.isBlank()) {
                        accountKey = (!latestMessengerPsid.isBlank()) ? latestMessengerPsid : "student_" + sessionId;
                    }
                    accountKeyBySession.put(sessionId, accountKey);
                    linkStore.saveToken(accountKey, accessToken);

                    exchange.getResponseHeaders().add("Set-Cookie",
                            "acct=" + urlEncode(accountKey) + "; Path=/; HttpOnly; SameSite=Lax");
                    exchange.getResponseHeaders().set("Location", "/login?google_ok=1");
                    exchange.sendResponseHeaders(302, -1);
                    exchange.close();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    sendText(exchange, 500, "text/plain; charset=UTF-8", "Interrupted: " + e.getMessage());
                } catch (Exception e) {
                    sendText(exchange, 500, "text/plain; charset=UTF-8", "Error: " + e.getMessage());
                }
            });

            // Save reminder time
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

                    String accountKey = resolveAccountKey(cookies, sessionId, linkStore);
                    if (accountKey == null || accountKey.isBlank()) {
                        accountKey = (!latestMessengerPsid.isBlank()) ? latestMessengerPsid : "student_" + sessionId;
                    }
                    accountKeyBySession.put(sessionId, accountKey);
                    linkStore.saveReminderTime(accountKey, time);

                    exchange.getResponseHeaders().add("Set-Cookie",
                            "acct=" + urlEncode(accountKey) + "; Path=/; HttpOnly; SameSite=Lax");
                    exchange.getResponseHeaders().set("Location", "/login?saved=1");
                    exchange.sendResponseHeaders(302, -1);
                    exchange.close();
                } catch (Exception e) {
                    sendText(exchange, 500, "text/plain; charset=UTF-8", "Error: " + e.getMessage());
                }
            });

            // Direct in-page chatbot endpoint (students can chat on the web page without Messenger)
            server.createContext("/api/chat", exchange -> {
                try {
                    if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                        sendText(exchange, 405, "application/json; charset=UTF-8", "{\"reply\":\"Method not allowed\"}");
                        return;
                    }
                    String sessionId = getOrCreateSession(exchange);
                    Map<String, String> cookies = parseCookies(exchange);
                    String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    String rawMsg = parseQuery(body).getOrDefault("message", "").trim();
                    String lower = rawMsg.toLowerCase();

                    String accountKey = resolveAccountKey(cookies, sessionId, linkStore);
                    String token = findAnyLinkedGoogleToken(accountKey, linkStore);

                    String reply;
                    if (lower.isEmpty()) {
                        reply = "Send 'due' or 'reminders' to check your next deadline.";
                    } else if (lower.equals("due") || lower.equals("reminder") || lower.equals("reminders")) {
                        reply = classroomService.getNextDeadlineAfterNewestTurnedIn(token, "");
                    } else {
                        reply = "I'm RemindBot! Type 'due' or 'reminders' to check your next upcoming Google Classroom deadline, or set your daily reminder time above.";
                    }

                    String json = "{\"reply\":\"" + escapeJson(reply) + "\"}";
                    sendText(exchange, 200, "application/json; charset=UTF-8", json);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    sendText(exchange, 500, "application/json; charset=UTF-8", "{\"reply\":\"Interrupted\"}");
                } catch (Exception e) {
                    sendText(exchange, 500, "application/json; charset=UTF-8",
                            "{\"reply\":\"" + escapeJson("Error: " + e.getMessage()) + "\"}");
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
                            linkStore.markMessengerConnected(senderId, senderId);

                            String trimmed = text.trim().toLowerCase();
                            if (trimmed.equals("reminders") || trimmed.equals("reminder") || trimmed.equals("due")) {
                                String token = findAnyLinkedGoogleToken(senderId, linkStore);
                                String reply = classroomService.getNextDeadlineAfterNewestTurnedIn(token, "");
                                sendMessengerText(httpClient, messengerPageToken, senderId, reply);
                            } else {
                                sendMessengerText(httpClient, messengerPageToken, senderId,
                                        "Hi! I'm RemindBot. Send 'due' or 'reminders' to see your next deadline, or open "
                                                + publicBaseUrl + "/login to link Google Classroom and set your reminder time.");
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

    public static String buildMessengerChatUrl(String pageUsername, String pageId) {
        if (pageUsername != null && !pageUsername.isBlank()) {
            return "https://m.me/" + pageUsername.trim().replaceAll("^@+", "");
        }
        if (pageId != null && !pageId.isBlank()) {
            return "https://m.me/" + pageId.trim();
        }
        return "";
    }

    public static String extractSessionFromState(String state, HttpExchange exchange) {
        if (state != null && (state.startsWith("fb:") || state.startsWith("gg:"))) {
            String[] parts = state.split(":");
            if (parts.length >= 2 && !parts[1].isBlank()) {
                return parts[1];
            }
        }
        return getOrCreateSession(exchange);
    }

    public static String resolveAccountKey(Map<String, String> cookies, String sessionId, LinkStore linkStore) {
        String inMem = accountKeyBySession.get(sessionId);
        if (inMem != null && !inMem.isBlank()) {
            return inMem;
        }
        String fromCookie = cookies.get("acct");
        if (fromCookie != null && !fromCookie.isBlank()) {
            accountKeyBySession.put(sessionId, fromCookie);
            return fromCookie;
        }
        if (!latestMessengerPsid.isBlank() && linkStore.get(latestMessengerPsid) != null) {
            accountKeyBySession.put(sessionId, latestMessengerPsid);
            return latestMessengerPsid;
        }
        return null;
    }

    public static String findAnyLinkedGoogleToken(LinkStore linkStore) {
        if (linkStore == null) {
            return "";
        }
        for (StudentLink s : linkStore.allLinks()) {
            if (!s.getGoogleAccessToken().isBlank()) {
                return s.getGoogleAccessToken();
            }
        }
        return "";
    }

    public static String findAnyLinkedGoogleToken(String accountKey, LinkStore linkStore) {
        if (accountKey != null && !accountKey.isBlank() && linkStore != null) {
            StudentLink direct = linkStore.get(accountKey);
            if (direct != null && !direct.getGoogleAccessToken().isBlank()) {
                return direct.getGoogleAccessToken();
            }
        }
        return findAnyLinkedGoogleToken(linkStore);
    }

    public static String findAnyLinkedGoogleToken(Object a, Object b) {
        if (b instanceof LinkStore ls) {
            return findAnyLinkedGoogleToken(a instanceof String s ? s : null, ls);
        }
        if (a instanceof LinkStore ls) {
            return findAnyLinkedGoogleToken(ls);
        }
        return "";
    }

    public static String findAnyLinkedGoogleToken(Object a, Object b, Object c) {
        if (b instanceof LinkStore ls) {
            return findAnyLinkedGoogleToken(a instanceof String s ? s : null, ls);
        }
        if (a instanceof LinkStore ls) {
            return findAnyLinkedGoogleToken(ls);
        }
        return "";
    }

    public static String getOrCreateSession(HttpExchange exchange) {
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

    public static Map<String, String> parseCookies(HttpExchange exchange) {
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

    public static void sendMessengerText(HttpClient client, String pageToken, String psid, String text)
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

    public static Map<String, String> loadDotEnv(Path path) {
        Map<String, String> map = new HashMap<>();
        if (!Files.exists(path)) {
            return map;
        }
        try {
            for (String raw : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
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
        } catch (IOException ignored) {
        }
        return map;
    }

    public static String getEnv(Map<String, String> env, String key, String fallback) {
        String s = System.getenv(key);
        if (s != null && !s.isBlank()) {
            return s.trim();
        }
        String f = env.get(key);
        return (f != null && !f.isBlank()) ? f.trim() : fallback;
    }

    public static String trimTrailingSlash(String url) {
        if (url == null) {
            return "";
        }
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }

    public static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> params = new HashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) {
            return params;
        }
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

    public static String extractSenderId(String json) {
        Matcher m = Pattern.compile("\"sender\"\\s*:\\s*\\{\\s*\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }

    public static String extractRecipientId(String json) {
        Matcher m = Pattern.compile("\"recipient\"\\s*:\\s*\\{\\s*\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }

    public static String extractJsonString(String json, String key) {
        if (json == null) {
            return null;
        }
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(json);
        return m.find()
                ? m.group(1).replace("\\\"", "\"").replace("\\\\", "\\").replace("\\n", "\n")
                : null;
    }

    public static String escapeJson(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }

    public static String escapeHtml(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    public static String urlEncode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    public static void sendText(HttpExchange ex, int code, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        if ("HEAD".equalsIgnoreCase(ex.getRequestMethod())) {
            ex.sendResponseHeaders(code, -1);
            ex.close();
            return;
        }
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes); //
        }
    }
}