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
    import java.security.MessageDigest;
    import java.security.SecureRandom;
    import javax.crypto.Mac;
    import javax.crypto.spec.SecretKeySpec;
    import java.time.Instant;
    import java.time.LocalDate;
    import java.time.LocalTime;
    import java.time.ZoneId;
    import java.time.format.DateTimeFormatter;
    import java.util.ArrayList;
    import java.util.Base64;
    import java.util.HashMap;
    import java.util.LinkedHashMap;
    import java.util.List;
    import java.util.Locale;
    import java.util.Map;
    import java.util.Set;
    import java.util.concurrent.ConcurrentHashMap;
    import java.util.concurrent.Executors;
    import java.util.concurrent.ScheduledExecutorService;
    import java.util.concurrent.TimeUnit;
    import java.util.regex.Matcher;
    import java.util.regex.Pattern;
    
    public class Main {
        private static final DateTimeFormatter HM_FORMAT = DateTimeFormatter.ofPattern("HH:mm");
        private static final SecureRandom RANDOM = new SecureRandom();
    
        // Set from env at startup
        private static String graphVersion = "v23.0";
        private static boolean cookieSecure = false;
        private static String googleClientId = "";
        private static String googleClientSecret = "";
        private static byte[] stateKey = new byte[0];
    
        // sessionId -> student's account key (Messenger PSID, or fb_/student_ fallback)
        private static final Map<String, String> accountKeyBySession = new ConcurrentHashMap<>();
        // Sessions that finished Facebook login (or came in through the Messenger "login" link)
        private static final Set<String> facebookDoneSessions = ConcurrentHashMap.newKeySet();
        // OAuth "state" -> sessionId
        private static final Map<String, String> sessionByOauthState = new ConcurrentHashMap<>();
        // One-time code sent in Messenger -> PSID (so the website knows which student is logging in)
        private static final Map<String, String> psidByLinkCode = new ConcurrentHashMap<>();
        private static volatile String latestMessengerPsid = "";
        // Sessions that already got the automatic first Messenger message
        private static final Set<String> messengerAnnouncedSessions = ConcurrentHashMap.newKeySet();
        // OAuth codes already handled (Facebook/Google accept each code only once) -> time first seen
        private static final Map<String, Long> usedOauthCodes = new ConcurrentHashMap<>();
    
        public static void main(String[] args) throws Exception {
            Map<String, String> env = loadDotEnv(Path.of(".env"));
    
            int port = Integer.parseInt(getEnv(env, "PORT", "8080"));
            String publicBaseUrl = stripTrailingSlash(getEnv(env, "PUBLIC_BASE_URL", "http://localhost:" + port));
            cookieSecure = publicBaseUrl.startsWith("https://");
            graphVersion = getEnv(env, "GRAPH_API_VERSION", "v23.0");
            ZoneId zone = ZoneId.of(getEnv(env, "TIMEZONE", "Asia/Manila"));
            Path dataDir = Path.of(getEnv(env, "DATA_DIR", "."));
    
            googleClientId = getEnv(env, "GOOGLE_CLIENT_ID", "");
            googleClientSecret = getEnv(env, "GOOGLE_CLIENT_SECRET", "");
            String googleRedirectUri = getEnv(env, "GOOGLE_REDIRECT_URI", publicBaseUrl + "/auth/google/callback");
    
            String facebookAppId = getEnv(env, "FACEBOOK_APP_ID", "");
            String facebookAppSecret = getEnv(env, "FACEBOOK_APP_SECRET", "");
            String facebookRedirectUri = getEnv(env, "FACEBOOK_REDIRECT_URI", publicBaseUrl + "/auth/facebook/callback");
    
            String messengerPageToken = getEnv(env, "MESSENGER_PAGE_ACCESS_TOKEN", "");
            String messengerVerifyToken = getEnv(env, "MESSENGER_VERIFY_TOKEN", "");
            // Where the "Open Messenger" button on the landing page goes, e.g. https://m.me/YourPageName
            String messengerUrl = getEnv(env, "MESSENGER_PAGE_URL", "https://www.messenger.com");
            // Key used to sign OAuth "state" so logins survive server restarts
            stateKey = getEnv(env, "STATE_SECRET",
                    facebookAppSecret + "|" + googleClientSecret + "|remindbot").getBytes(StandardCharsets.UTF_8);
    
            LinkStore linkStore = new LinkStore(dataDir.resolve("student_links.json"));
            StudyStore studyStore = new StudyStore(dataDir.resolve("study_store.txt"));
    
            try (HttpClient httpClient = HttpClient.newHttpClient()) {
                ClassroomService classroomService = new ClassroomService(httpClient, zone);
                ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    
                // Checks every 10s so each student's HH:mm reminder fires automatically
                scheduler.scheduleAtFixedRate(() -> {
                    try {
                        if (messengerPageToken.isBlank()) {
                            return;
                        }
                        String todayStr = LocalDate.now(zone).toString();
                        LocalTime nowTime = LocalTime.now(zone).withSecond(0).withNano(0);
    
                        for (StudentLink link : linkStore.allLinks()) {
                            if (!link.hasGoogle()) continue;
                            if (todayStr.equals(link.getLastSentDate())) continue;
    
                            LocalTime scheduled = link.parsedReminderTime().withSecond(0).withNano(0);
                            if (nowTime.isBefore(scheduled)) continue;
    
                            String targetPsid = link.getPsid();
                            if (targetPsid == null || targetPsid.isBlank()
                                    || targetPsid.startsWith("fb_") || targetPsid.startsWith("student_")) {
                                targetPsid = latestMessengerPsid;
                            }
                            if (targetPsid == null || targetPsid.isBlank()) continue;
    
                            try {
                                System.out.println("[Reminder] Sending to " + targetPsid + " at " + link.getReminderTime());
                                String token = freshGoogleToken(httpClient, linkStore, link);
                                String msg = classroomService.getNextDeadlineAfterNewestTurnedIn(token, "⏰ ");
                                sendMessengerText(httpClient, messengerPageToken, targetPsid, msg);
                                linkStore.markSentToday(link.getPsid(), todayStr);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                return;
                            } catch (Exception e) {
                                System.err.println("[Reminder] Error: " + e.getMessage());
                            }
                        }
                    } catch (Throwable t) {
                        // Never let an exception kill the scheduler
                        System.err.println("[Scheduler] Unexpected error: " + t);
                    }
                }, 5, 10, TimeUnit.SECONDS);
    
                HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
    
                // Health check (used by hosting platforms)
                server.createContext("/health", exchange ->
                        sendText(exchange, 200, "text/plain; charset=UTF-8", "ok"));
    
                // Messenger "login" button link -> binds this browser session to the student's PSID
                server.createContext("/link", exchange -> {
                    String code = parseQuery(exchange.getRequestURI().getRawQuery()).get("c");
                    String psid = (code == null) ? null : psidByLinkCode.remove(code);
                    if (psid == null) {
                        sendText(exchange, 400, "text/plain; charset=UTF-8",
                                "This link is invalid or already used. Message the page \"login\" again to get a new one.");
                        return;
                    }
                    String sessionId = getOrCreateSession(exchange);
                    resolveAccountKey(sessionId, psid, linkStore);
                    facebookDoneSessions.add(sessionId);
                    maybeSendFirstMessageOnFullConnect(sessionId, linkStore, httpClient, classroomService, messengerPageToken);
                    redirect(exchange, nextPageAfterLogin(sessionId, linkStore));
                });
    
                // Landing page: shown once the student is logged in with BOTH Facebook and Google
                server.createContext("/landing", exchange -> {
                    try {
                        String sessionId = getOrCreateSession(exchange);
                        if (!isFullyConnected(sessionId, linkStore)) {
                            redirect(exchange, "/");
                            return;
                        }
                        StudentLink link = linkStore.get(accountKeyBySession.get(sessionId));
                        String time = link.getReminderTime();
                        boolean saved = "1".equals(parseQuery(exchange.getRequestURI().getRawQuery()).get("saved"));
    
                        String html = loadLandingHtml()
                                .replace("{{REMINDER_TIME}}", escapeHtml(time))
                                .replace("{{REMINDER_TIME_12H}}", escapeHtml(to12Hour(time)))
                                .replace("{{SAVED}}", saved ? "true" : "false")
                                .replace("{{MESSENGER_URL}}", escapeHtml(messengerUrl));
                        sendText(exchange, 200, "text/html; charset=UTF-8", html);
                    } catch (Exception e) {
                        sendText(exchange, 500, "text/plain; charset=UTF-8", "Error: " + e.getMessage());
                    }
                });
    
                // Student login page
                server.createContext("/", exchange -> {
                    String sessionId = getOrCreateSession(exchange);
    
                    // Already logged in with both -> go straight to the landing page
                    if (isFullyConnected(sessionId, linkStore)) {
                        redirect(exchange, "/landing");
                        return;
                    }
    
                    String accountKey = accountKeyBySession.get(sessionId);
                    StudentLink link = (accountKey != null) ? linkStore.get(accountKey) : null;
    
                    boolean fbConnected = accountKey != null && !accountKey.isBlank();
                    boolean googleConnected = link != null && link.hasGoogle();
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
    
                // Start Facebook Login
                server.createContext("/auth/facebook", exchange -> {
                    if (facebookAppId.isBlank()) {
                        sendText(exchange, 400, "text/plain; charset=UTF-8", "Missing FACEBOOK_APP_ID");
                        return;
                    }
                    String sessionId = getOrCreateSession(exchange);
                    String state = signState("fb", sessionId);
    
                    String authUrl = "https://www.facebook.com/" + graphVersion + "/dialog/oauth"
                            + "?client_id=" + urlEncode(facebookAppId)
                            + "&redirect_uri=" + urlEncode(facebookRedirectUri)
                            + "&state=" + urlEncode(state)
                            + "&scope=" + urlEncode("public_profile");
                    redirect(exchange, authUrl);
                });
    
                // Facebook Login callback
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
                        String sessionId = verifyState("fb", state);
                        if (code == null || code.isBlank() || sessionId == null) {
                            sendText(exchange, 400, "text/plain; charset=UTF-8",
                                    "This Facebook login link expired or was already used. Go back to the home page and click Continue with Facebook again.");
                            return;
                        }
                        // Same code twice (page reload, Back button, double request): don't fail, just continue
                        if (!claimOauthCode("fb:" + code)) {
                            redirect(exchange, nextPageAfterLogin(sessionId, linkStore));
                            return;
                        }
    
                        String tokenUrl = "https://graph.facebook.com/" + graphVersion + "/oauth/access_token"
                                + "?client_id=" + urlEncode(facebookAppId)
                                + "&client_secret=" + urlEncode(facebookAppSecret)
                                + "&redirect_uri=" + urlEncode(facebookRedirectUri)
                                + "&code=" + urlEncode(code);
    
                        HttpResponse<String> tokenRes = httpClient.send(
                                HttpRequest.newBuilder().uri(URI.create(tokenUrl)).GET().build(),
                                HttpResponse.BodyHandlers.ofString());
                        String fbUserToken = extractJsonString(tokenRes.body(), "access_token");
    
                        if (fbUserToken == null || fbUserToken.isBlank()) {
                            if (facebookDoneSessions.contains(sessionId)) {
                                redirect(exchange, nextPageAfterLogin(sessionId, linkStore));
                                return;
                            }
                            sendText(exchange, 400, "text/plain; charset=UTF-8",
                                    "Facebook did not accept the login code (it may have been used already). "
                                            + "Go back to the home page and try again.\n" + tokenRes.body());
                            return;
                        }
    
                        String fbId = "fb_user";
                        HttpResponse<String> meRes = httpClient.send(
                                HttpRequest.newBuilder()
                                        .uri(URI.create("https://graph.facebook.com/" + graphVersion
                                                + "/me?fields=id&access_token=" + urlEncode(fbUserToken)))
                                        .GET().build(),
                                HttpResponse.BodyHandlers.ofString());
                        String parsedId = extractJsonString(meRes.body(), "id");
                        if (parsedId != null && !parsedId.isBlank()) {
                            fbId = "fb_" + parsedId;
                        }
    
                        String key = resolveAccountKey(sessionId, fbId, linkStore);
                        facebookDoneSessions.add(sessionId);
                        System.out.println("[Facebook Login] Session bound to " + key);
                        redirect(exchange, nextPageAfterLogin(sessionId, linkStore));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        sendText(exchange, 500, "text/plain; charset=UTF-8", "Interrupted: " + e.getMessage());
                    } catch (Exception e) {
                        sendText(exchange, 500, "text/plain; charset=UTF-8", "Error: " + e.getMessage());
                    }
                });
    
                // Start Google OAuth
                server.createContext("/auth/google", exchange -> {
                    if (googleClientId.isBlank()) {
                        sendText(exchange, 400, "text/plain; charset=UTF-8", "Missing GOOGLE_CLIENT_ID");
                        return;
                    }
                    String sessionId = getOrCreateSession(exchange);
                    String state = signState("gg", sessionId);
    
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
                    redirect(exchange, authUrl);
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
                        String sessionId = verifyState("gg", state);
                        if (code == null || code.isBlank() || sessionId == null) {
                            sendText(exchange, 400, "text/plain; charset=UTF-8",
                                    "This Google login link expired or was already used. Go back to the home page and click Continue with Google again.");
                            return;
                        }
                        if (!claimOauthCode("gg:" + code)) {
                            redirect(exchange, nextPageAfterLogin(sessionId, linkStore));
                            return;
                        }
    
                        String tokenBody = "code=" + urlEncode(code)
                                + "&client_id=" + urlEncode(googleClientId)
                                + "&client_secret=" + urlEncode(googleClientSecret)
                                + "&redirect_uri=" + urlEncode(googleRedirectUri)
                                + "&grant_type=authorization_code";
    
                        HttpResponse<String> tokenRes = httpClient.send(
                                HttpRequest.newBuilder()
                                        .uri(URI.create("https://oauth2.googleapis.com/token"))
                                        .header("Content-Type", "application/x-www-form-urlencoded")
                                        .POST(HttpRequest.BodyPublishers.ofString(tokenBody))
                                        .build(),
                                HttpResponse.BodyHandlers.ofString());
    
                        String accessToken = extractJsonString(tokenRes.body(), "access_token");
                        if (accessToken == null || accessToken.isBlank()) {
                            sendText(exchange, 500, "text/plain; charset=UTF-8",
                                    "Failed to get Google access token:\n" + tokenRes.body());
                            return;
                        }
                        String refreshToken = extractJsonString(tokenRes.body(), "refresh_token");
                        Long expiresIn = extractJsonLong(tokenRes.body(), "expires_in");
                        long expiry = Instant.now().getEpochSecond() + (expiresIn == null ? 3600L : expiresIn);
    
                        String key = resolveAccountKey(sessionId, "student_" + sessionId, linkStore);
                        linkStore.saveGoogleTokens(key, accessToken, refreshToken, expiry);
                        System.out.println("[Google Login] Bound Classroom token to " + key
                                + (refreshToken == null ? " (no refresh token)" : " (with refresh token)"));
                        maybeSendFirstMessageOnFullConnect(sessionId, linkStore, httpClient, classroomService, messengerPageToken);
                        redirect(exchange, nextPageAfterLogin(sessionId, linkStore));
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
                        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                        String time = parseQuery(body).get("time");
    
                        String key = resolveAccountKey(sessionId, "student_" + sessionId, linkStore);
                        linkStore.saveReminderTime(key, time);
                        System.out.println("[Time Saved] " + key + " -> " + linkStore.getOrCreate(key).getReminderTime());
                        redirect(exchange, isFullyConnected(sessionId, linkStore) ? "/landing?saved=1" : "/?saved=1");
                    } catch (Exception e) {
                        sendText(exchange, 500, "text/plain; charset=UTF-8", "Error: " + e.getMessage());
                    }
                });
    
                // Dashboard page (requires full login)
                server.createContext("/app", exchange -> {
                    try {
                        if (currentKey(exchange, linkStore) == null) {
                            redirect(exchange, "/");
                            return;
                        }
                        sendText(exchange, 200, "text/html; charset=UTF-8", DashboardPage.HTML);
                    } catch (Exception e) {
                        sendText(exchange, 500, "text/plain; charset=UTF-8", "Error: " + e.getMessage());
                    }
                });
    
                // Dashboard APIs
                server.createContext("/api", exchange -> {
                    String key = currentKey(exchange, linkStore);
                    if (key == null) {
                        sendText(exchange, 401, "text/plain; charset=UTF-8", "login required");
                        return;
                    }
                    DashboardApi.handle(exchange, key, studyStore, linkStore,
                            classroomService, httpClient, zone);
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
                                    String token = (link != null && link.hasGoogle())
                                            ? freshGoogleToken(httpClient, linkStore, link)
                                            : findAnyLinkedGoogleToken(httpClient, linkStore);
                                    String reply = classroomService.getNextDeadlineAfterNewestTurnedIn(token, "");
                                    sendMessengerText(httpClient, messengerPageToken, senderId, reply);
                                } else if (trimmed.equals("login") || trimmed.equals("connect") || trimmed.equals("link")) {
                                    String linkCode = randomId("lc");
                                    psidByLinkCode.put(linkCode, senderId);
                                    sendMessengerText(httpClient, messengerPageToken, senderId,
                                            "Log in with Facebook and Google here:\n"
                                                    + publicBaseUrl + "/link?c=" + urlEncode(linkCode));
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
                System.out.println("Server running at " + publicBaseUrl + " on port " + port
                        + " (timezone " + zone + ", now " + LocalTime.now(zone).format(HM_FORMAT) + ")");
                Thread.currentThread().join();
            }
        }
    
        // ---------- Landing page helpers ----------
    
        /** True the first time a login code is seen, false if it was already handled. */
        private static boolean claimOauthCode(String key) {
            long now = Instant.now().getEpochSecond();
            usedOauthCodes.values().removeIf(t -> t < now - 1800);
            return usedOauthCodes.putIfAbsent(key, now) == null;
        }
    
        /** True once this browser session has finished BOTH Facebook and Google login. */
        private static boolean isFullyConnected(String sessionId, LinkStore store) {
            if (!facebookDoneSessions.contains(sessionId)) return false;
            String key = accountKeyBySession.get(sessionId);
            if (key == null) return false;
            StudentLink link = store.get(key);
            return link != null && link.hasGoogle();
        }
    
        /** Where to send the student after a login step: the landing page if both are done, else the login page. */
        private static String nextPageAfterLogin(String sessionId, LinkStore store) {
            return isFullyConnected(sessionId, store) ? "/landing" : "/";
        }
    
        /** If this session just became fully connected, send its first message to the student's Messenger account. */
        private static void maybeSendFirstMessageOnFullConnect(String sessionId, LinkStore store,
                HttpClient httpClient, ClassroomService classroomService, String messengerPageToken) {
            if (!isFullyConnected(sessionId, store)) return;
            String psid = accountKeyBySession.get(sessionId);
            if (psid == null || psid.isBlank()) return;
            if (!messengerAnnouncedSessions.add(sessionId)) return;
            try {
                StudentLink link = store.get(psid);
                if (link == null || !link.hasGoogle()) return;
                String token = freshGoogleToken(httpClient, store, link);
                String msg = classroomService.getNextDeadlineAfterNewestTurnedIn(token, "✅ Connected! ");
                sendMessengerText(httpClient, messengerPageToken, psid, msg);
            } catch (Exception e) {
                System.err.println("[Connect] Failed to send first message: " + e.getMessage());
            }
        }
    
        /** Returns the connected student key for this browser session, or null if not fully connected. */
        private static String currentKey(HttpExchange exchange, LinkStore linkStore) {
            String sessionId = getOrCreateSession(exchange);
            if (!isFullyConnected(sessionId, linkStore)) return null;
            return accountKeyBySession.get(sessionId);
        }
    
        private static Map<String, Object> itemMap(StudyStore.Item item) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", item.id);
            m.put("text", item.text);
            m.put("done", item.done);
            return m;
        }
    
        private static Map<String, Object> stateMap(String key, StudyStore studyStore, ZoneId zone) {
            List<Object> tasks = new ArrayList<>();
            for (StudyStore.Item t : studyStore.tasks(key)) tasks.add(itemMap(t));
            List<Object> notes = new ArrayList<>();
            for (StudyStore.Item n : studyStore.notes(key)) notes.add(itemMap(n));
            Map<String, Object> stats = new LinkedHashMap<>();
            LocalDate today = LocalDate.now(zone);
            stats.put("today", studyStore.focusToday(key, today));
            stats.put("total", studyStore.focusTotal(key));
            stats.put("streak", studyStore.streak(key, today));
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("tasks", tasks);
            root.put("notes", notes);
            root.put("stats", stats);
            return root;
        }

        /** Reads landing.html from the jar/classpath (src/main/resources), or from the working folder. */
        /** Returns the built-in landing page. */
        private static String loadLandingHtml() {
            return LandingPage.HTML;
        }
    
        private static String to12Hour(String hhmm) {
            try {
                return LocalTime.parse(hhmm).format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH));
            } catch (Exception e) {
                return hhmm;
            }
        }
    
        // ---------- Google tokens ----------
    
        /** Returns a valid Google access token, refreshing it with the refresh token when expired. */
        public static String freshGoogleToken(HttpClient client, LinkStore store, StudentLink link) {
            if (link == null) return "";
            String access = link.getGoogleAccessToken();
            long now = Instant.now().getEpochSecond();
            boolean stillValid = !access.isBlank() && link.getGoogleTokenExpiry() > now + 120;
            if (stillValid) return access;
    
            String refresh = link.getGoogleRefreshToken();
            if (refresh.isBlank()) return access; // nothing we can do; caller will see a Google error
    
            try {
                String body = "client_id=" + urlEncode(googleClientId)
                        + "&client_secret=" + urlEncode(googleClientSecret)
                        + "&refresh_token=" + urlEncode(refresh)
                        + "&grant_type=refresh_token";
                HttpResponse<String> res = client.send(
                        HttpRequest.newBuilder()
                                .uri(URI.create("https://oauth2.googleapis.com/token"))
                                .header("Content-Type", "application/x-www-form-urlencoded")
                                .POST(HttpRequest.BodyPublishers.ofString(body))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
                String newAccess = extractJsonString(res.body(), "access_token");
                if (newAccess != null && !newAccess.isBlank()) {
                    Long expiresIn = extractJsonLong(res.body(), "expires_in");
                    store.saveGoogleTokens(link.getPsid(), newAccess, null,
                            now + (expiresIn == null ? 3600L : expiresIn));
                    return newAccess;
                }
                System.err.println("[Google Refresh] Failed: " + res.body());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                System.err.println("[Google Refresh] Error: " + e.getMessage());
            }
            return access;
        }
    
        public static String findAnyLinkedGoogleToken(HttpClient client, LinkStore store) {
            for (StudentLink s : store.allLinks()) {
                if (s.hasGoogle()) {
                    return freshGoogleToken(client, store, s);
                }
            }
            return "";
        }
    
        // ---------- Accounts and sessions ----------
    
        /** Decides which account key this browser session belongs to, and remembers it. */
        private static String resolveAccountKey(String sessionId, String fallbackKey, LinkStore store) {
            String existing = accountKeyBySession.get(sessionId);
            String key;
            if (existing != null && !existing.isBlank()
                    && !existing.startsWith("fb_") && !existing.startsWith("student_")) {
                key = existing; // already bound to a real Messenger PSID via the /link code
            } else if (!latestMessengerPsid.isBlank()) {
                key = latestMessengerPsid;
            } else if (existing != null && !existing.isBlank()) {
                key = existing;
            } else {
                key = fallbackKey;
            }
    
            // If the session moves to a different key (for example Google was done first under a
            // temporary student_ key), carry the Google tokens over so the student stays connected.
            if (existing != null && !existing.isBlank() && !existing.equals(key)) {
                StudentLink old = store.get(existing);
                StudentLink current = store.getOrCreate(key);
                if (old != null && old.hasGoogle() && !current.hasGoogle()) {
                    String rt = old.getGoogleRefreshToken();
                    store.saveGoogleTokens(key, old.getGoogleAccessToken(),
                            (rt == null || rt.isBlank()) ? null : rt, old.getGoogleTokenExpiry());
                }
            }
    
            accountKeyBySession.put(sessionId, key);
            store.getOrCreate(key);
            return key;
        }
    
        private static String getOrCreateSession(HttpExchange exchange) {
            String sid = parseCookies(exchange).get("sid");
            if (sid != null && !sid.isBlank()) {
                return sid;
            }
            String newSid = randomId("sess");
            exchange.getResponseHeaders().add("Set-Cookie",
                    "sid=" + urlEncode(newSid) + "; Path=/; HttpOnly; SameSite=Lax"
                            + (cookieSecure ? "; Secure" : ""));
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
    
        private static String randomId(String prefix) {
            byte[] bytes = new byte[24];
            RANDOM.nextBytes(bytes);
            return prefix + "_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        }
    
        /** Builds a signed, expiring OAuth state that carries the session id (works across restarts). */
        private static String signState(String prefix, String sessionId) {
            long expiry = Instant.now().getEpochSecond() + 900; // valid 15 minutes
            String payload = prefix + "|" + sessionId + "|" + expiry;
            String p = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
            return p + "." + hmac(p);
        }
    
        /** Returns the session id if the state is genuine and not expired, otherwise null. */
        private static String verifyState(String prefix, String state) {
            if (state == null) return null;
            int dot = state.lastIndexOf('.');
            if (dot <= 0) return null;
            String p = state.substring(0, dot);
            String sig = state.substring(dot + 1);
            if (!MessageDigest.isEqual(hmac(p).getBytes(StandardCharsets.UTF_8),
                    sig.getBytes(StandardCharsets.UTF_8))) {
                return null;
            }
            try {
                String payload = new String(Base64.getUrlDecoder().decode(p), StandardCharsets.UTF_8);
                String[] parts = payload.split("\\|");
                if (parts.length != 3 || !parts[0].equals(prefix)) return null;
                if (Long.parseLong(parts[2]) < Instant.now().getEpochSecond()) return null;
                return parts[1];
            } catch (Exception e) {
                return null;
            }
        }
    
        private static String hmac(String data) {
            try {
                Mac mac = Mac.getInstance("HmacSHA256");
                mac.init(new SecretKeySpec(stateKey, "HmacSHA256"));
                return Base64.getUrlEncoder().withoutPadding()
                        .encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    
        // ---------- HTTP helpers ----------
    
        private static void redirect(HttpExchange exchange, String location) throws IOException {
            exchange.getResponseHeaders().set("Location", location);
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        }
    
        private static void sendMessengerText(HttpClient client, String pageToken, String psid, String text)
                throws IOException, InterruptedException {
            String safeText = text.length() > 1800 ? text.substring(0, 1799) + "…" : text;
            String payload = "{\"recipient\":{\"id\":\"" + escapeJson(psid) + "\"},"
                    + "\"messaging_type\":\"RESPONSE\","
                    + "\"message\":{\"text\":\"" + escapeJson(safeText) + "\"}}";
            String url = "https://graph.facebook.com/" + graphVersion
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
            } catch (IOException ignored) {
            }
            return map;
        }
    
        /** Real environment variables (set on the host) win over the .env file. */
        private static String getEnv(Map<String, String> env, String key, String fallback) {
            String s = System.getenv(key);
            if (s != null && !s.isBlank()) return s.trim();
            String f = env.get(key);
            return (f != null && !f.isBlank()) ? f.trim() : fallback;
        }
    
        private static String stripTrailingSlash(String s) {
            return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
        }
    
        public static Map<String, String> parseQuery(String rawQuery) {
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
    
        private static Long extractJsonLong(String json, String key) {
            if (json == null) return null;
            Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(\\d+)").matcher(json);
            return m.find() ? Long.parseLong(m.group(1)) : null;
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