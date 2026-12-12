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
import java.util.Base64;
import java.util.HashMap;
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
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final String WELCOME_TEXT =
            "✅ Welcome! Your Facebook Messenger and Google Classroom accounts are now connected.\n\n"
                    + "I'll remind you of your next deadline every day at your chosen time. "
                    + "Send \"due\" anytime to check right now.";

    // Set from env at startup
    private static String graphVersion = "v23.0";
    private static boolean cookieSecure = false;
    private static String googleClientId = "";
    private static String googleClientSecret = "";
    private static byte[] stateKey = new byte[0];

    // sessionId -> student's account key (real Messenger PSID, or fb_/student_ temporary key)
    private static final Map<String, String> accountKeyBySession = new ConcurrentHashMap<>();
    // Sessions that finished Facebook login (or linked Messenger)
    private static final Set<String> facebookDoneSessions = ConcurrentHashMap.newKeySet();
    // One-time code sent in Messenger ("login") -> PSID
    private static final Map<String, String> psidByLinkCode = new ConcurrentHashMap<>();
    // One-time code shown on the website (also used as m.me ?ref=) -> sessionId
    private static final Map<String, String> sessionByMessengerCode = new ConcurrentHashMap<>();
    private static final Map<String, String> codeBySession = new ConcurrentHashMap<>();
    // Sessions that already got the automatic first Messenger message
    private static final Set<String> messengerAnnouncedSessions = ConcurrentHashMap.newKeySet();
    // OAuth codes already handled -> time first seen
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
        // Best: MESSENGER_PAGE_URL=https://m.me/<your page username or id>  (needed for the one-tap link)
        String pageIdForLink = getEnv(env, "MESSENGER_PAGE_ID", "");
        String messengerUrl = getEnv(env, "MESSENGER_PAGE_URL",
                pageIdForLink.isBlank() ? "https://www.messenger.com" : "https://m.me/" + pageIdForLink);
        stateKey = getEnv(env, "STATE_SECRET",
                facebookAppSecret + "|" + googleClientSecret + "|remindbot").getBytes(StandardCharsets.UTF_8);

        System.out.println("[Config] Page token set: " + !messengerPageToken.isBlank()
                + ", verify token set: " + !messengerVerifyToken.isBlank()
                + ", messenger url: " + messengerUrl);

        LinkStore linkStore = new LinkStore(dataDir.resolve("student_links.json"));
        StudyStore studyStore = new StudyStore(dataDir.resolve("study_store.txt"));

        try (HttpClient httpClient = HttpClient.newHttpClient()) {
            ClassroomService classroomService = new ClassroomService(httpClient, zone);
            ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

            // Adds the "Get Started" button to the Page chat so one tap links the student
            if (!messengerPageToken.isBlank()) {
                setupGetStarted(httpClient, messengerPageToken);
            }

            // Checks every 10s so each student's HH:mm reminder fires automatically
            scheduler.scheduleAtFixedRate(() -> {
                try {
                    if (messengerPageToken.isBlank()) return;
                    String todayStr = LocalDate.now(zone).toString();
                    LocalTime nowTime = LocalTime.now(zone).withSecond(0).withNano(0);

                    for (StudentLink link : linkStore.allLinks()) {
                        if (!link.hasGoogle()) continue;
                        if (!isRealPsid(link.getPsid())) continue; // never guess a recipient
                        if (todayStr.equals(link.getLastSentDate())) continue;

                        LocalTime scheduled = link.parsedReminderTime().withSecond(0).withNano(0);
                        if (nowTime.isBefore(scheduled)) continue;

                        try {
                            System.out.println("[Reminder] Sending to " + link.getPsid() + " at " + link.getReminderTime());
                            String token = freshGoogleToken(httpClient, linkStore, link);
                            String msg = classroomService.getNextDeadlineAfterNewestTurnedIn(token, "⏰ ");
                            sendMessengerText(httpClient, messengerPageToken, link.getPsid(), msg);
                            linkStore.markSentToday(link.getPsid(), todayStr);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        } catch (Exception e) {
                            System.err.println("[Reminder] Error: " + e.getMessage());
                        }
                    }
                } catch (Throwable t) {
                    System.err.println("[Scheduler] Unexpected error: " + t);
                }
            }, 5, 10, TimeUnit.SECONDS);

            HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);

            // Health check (hosting platforms + uptime pingers)
            server.createContext("/health", exchange ->
                    sendText(exchange, 200, "text/plain; charset=UTF-8", "ok"));

            // Messenger "login" message link -> binds this browser session to the student's PSID
            server.createContext("/link", exchange -> {
                String code = parseQuery(exchange.getRequestURI().getRawQuery()).get("c");
                String psid = (code == null) ? null : psidByLinkCode.remove(code);
                if (psid == null) {
                    sendText(exchange, 400, "text/plain; charset=UTF-8",
                            "This link is invalid or already used. Message the page \"login\" again to get a new one.");
                    return;
                }
                String sessionId = getOrCreateSession(exchange);
                bindSessionToPsid(sessionId, psid, linkStore);
                facebookDoneSessions.add(sessionId);
                System.out.println("[Link] Session bound to real PSID " + psid);
                maybeSendFirstMessageOnFullConnect(sessionId, linkStore, httpClient, messengerPageToken);
                redirect(exchange, nextPageAfterLogin(sessionId, linkStore));
            });

            // One-tap Messenger page (m.me link with ?ref=CODE, plus a typed-code fallback)
            server.createContext("/messenger-link", exchange -> {
                String sessionId = getOrCreateSession(exchange);
                if (isRealPsid(accountKeyBySession.get(sessionId))) {
                    redirect(exchange, nextPageAfterLogin(sessionId, linkStore));
                    return;
                }
                String code = messengerCodeFor(sessionId);
                String openUrl = messengerUrl.contains("m.me/")
                        ? messengerUrl + (messengerUrl.contains("?") ? "&" : "?") + "ref=" + urlEncode(code)
                        : messengerUrl;
                String html = LoginPage.LINK
                        .replace("{{CODE}}", escapeHtml(code))
                        .replace("{{OPEN_URL}}", escapeHtml(openUrl));
                sendText(exchange, 200, "text/html; charset=UTF-8", html);
            });

            // Polled by the /messenger-link page
            server.createContext("/messenger-status", exchange -> {
                String sessionId = getOrCreateSession(exchange);
                boolean linked = isRealPsid(accountKeyBySession.get(sessionId));
                sendText(exchange, 200, "text/plain; charset=UTF-8", linked ? "linked" : "wait");
            });

            // Landing page: shown once the student has Facebook + Google + Messenger
            server.createContext("/landing", exchange -> {
                try {
                    String sessionId = getOrCreateSession(exchange);
                    if (!isFullyConnected(sessionId, linkStore)) {
                        redirect(exchange, "/");
                        return;
                    }
                    if (!isRealPsid(accountKeyBySession.get(sessionId))) {
                        redirect(exchange, "/messenger-link");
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

                if (isFullyConnected(sessionId, linkStore)) {
                    redirect(exchange, nextPageAfterLogin(sessionId, linkStore));
                    return;
                }

                String accountKey = accountKeyBySession.get(sessionId);
                StudentLink link = (accountKey != null) ? linkStore.get(accountKey) : null;

                boolean fbConnected = facebookDoneSessions.contains(sessionId);
                boolean googleConnected = link != null && link.hasGoogle();
                boolean messengerLinked = isRealPsid(accountKey);
                String currentTime = (link != null) ? link.getReminderTime() : "16:45";
                int count = (fbConnected ? 1 : 0) + (googleConnected ? 1 : 0) + (messengerLinked ? 1 : 0);

                String savedFlag = parseQuery(exchange.getRequestURI().getRawQuery()).get("saved");
                String notice = "1".equals(savedFlag)
                        ? "<div class='notice'>Reminder time saved: <b>" + escapeHtml(currentTime) + "</b></div>"
                        : "";

                String html = LoginPage.LOGIN
                        .replace("{{NOTICE}}", notice)
                        .replace("{{PROGRESS}}", String.valueOf(count * 100 / 3))
                        .replace("{{COUNT}}", String.valueOf(count))
                        .replace("{{FB_CLS}}", fbConnected ? "done" : "")
                        .replace("{{FB_ACTION}}", stepAction(fbConnected, "/auth/facebook", "Log in", "Redo"))
                        .replace("{{GG_CLS}}", googleConnected ? "done" : "")
                        .replace("{{GG_ACTION}}", stepAction(googleConnected, "/auth/google", "Log in", "Redo"))
                        .replace("{{MS_CLS}}", messengerLinked ? "done" : "")
                        .replace("{{MS_ACTION}}", stepAction(messengerLinked, "/messenger-link", "Open", "Done"))
                        .replace("{{TIME}}", escapeHtml(currentTime));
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
                                "This Facebook login link expired or was already used. Go back to the home page and click Log in again.");
                        return;
                    }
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
                                        + "Go back to the home page and try again.");
                        System.err.println("[Facebook Login] Token error: " + tokenRes.body());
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

                    maybeSendFirstMessageOnFullConnect(sessionId, linkStore, httpClient, messengerPageToken);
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
                                "This Google login link expired or was already used. Go back to the home page and click Log in again.");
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
                        System.err.println("[Google Login] Token error: " + tokenRes.body());
                        sendText(exchange, 500, "text/plain; charset=UTF-8",
                                "Failed to get a Google access token. Go back and try again.");
                        return;
                    }
                    String refreshToken = extractJsonString(tokenRes.body(), "refresh_token");
                    Long expiresIn = extractJsonLong(tokenRes.body(), "expires_in");
                    long expiry = Instant.now().getEpochSecond() + (expiresIn == null ? 3600L : expiresIn);

                    String key = resolveAccountKey(sessionId, "student_" + sessionId, linkStore);
                    linkStore.saveGoogleTokens(key, accessToken, refreshToken, expiry);
                    System.out.println("[Google Login] Bound Classroom token to " + key
                            + (refreshToken == null ? " (no refresh token)" : " (with refresh token)"));
                    maybeSendFirstMessageOnFullConnect(sessionId, linkStore, httpClient, messengerPageToken);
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
                            System.out.println("[Webhook] Verification OK");
                            sendText(exchange, 200, "text/plain; charset=UTF-8", ch == null ? "" : ch);
                        } else {
                            System.err.println("[Webhook] Verification FAILED (check MESSENGER_VERIFY_TOKEN)");
                            sendText(exchange, 403, "text/plain; charset=UTF-8", "Verification failed");
                        }
                        return;
                    }

                    if ("POST".equalsIgnoreCase(method)) {
                        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                        System.out.println("[Webhook] " + (body.length() > 600 ? body.substring(0, 600) + "…" : body));

                        boolean isEcho = body.contains("\"is_echo\":true") || body.contains("\"is_echo\": true");
                        String senderId = extractSenderId(body);
                        String recipientId = extractRecipientId(body);
                        String text = extractJsonString(body, "text");
                        String ref = extractRef(body);
                        boolean isPostback = body.contains("\"postback\"");

                        if (!isEcho && senderId != null && !senderId.isBlank()
                                && !senderId.equals(recipientId)
                                && (text != null || ref != null || isPostback)) {
                            if (messengerPageToken.isBlank()) {
                                System.err.println("[Webhook] MESSENGER_PAGE_ACCESS_TOKEN is empty, cannot reply");
                            } else {
                                handleIncoming(httpClient, linkStore, classroomService, messengerPageToken,
                                        publicBaseUrl, senderId, text, ref);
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
                    System.err.println("[Webhook] Error: " + e);
                    sendText(exchange, 500, "text/plain; charset=UTF-8", "Error: " + e.getMessage());
                }
            });

            server.start();
            System.out.println("Server running at " + publicBaseUrl + " on port " + port
                    + " (timezone " + zone + ", now " + LocalTime.now(zone).format(HM_FORMAT) + ")");
            Thread.currentThread().join();
        }
    }

    // ---------- Messenger message handling ----------

    /** Handles one incoming Messenger event: link code (ref or typed), Get Started, or a command. */
    private static void handleIncoming(HttpClient httpClient, LinkStore linkStore, ClassroomService classroomService,
                                       String pageToken, String publicBaseUrl, String senderId,
                                       String text, String ref) throws Exception {
        linkStore.getOrCreate(senderId);

        // 1) One-tap link: m.me/<page>?ref=CODE arrives as ref (Get Started or referral event)
        if (ref != null && tryLinkWithCode(httpClient, linkStore, pageToken, senderId, ref)) return;

        String trimmed = text == null ? "" : text.trim().toLowerCase();

        // 2) Typed code fallback
        if (text != null) {
            String upper = text.trim().toUpperCase(Locale.ROOT);
            String candidate = upper.startsWith("CODE ") ? upper.substring(5).trim() : upper;
            if (tryLinkWithCode(httpClient, linkStore, pageToken, senderId, candidate)) return;
        }

        // 3) Commands
        if (trimmed.equals("reminders") || trimmed.equals("reminder") || trimmed.equals("due")) {
            StudentLink link = linkStore.get(senderId);
            if (link == null || !link.hasGoogle()) {
                sendMessengerText(httpClient, pageToken, senderId,
                        "I can't see your Classroom yet. Send \"login\" to connect your school Google account.");
                return;
            }
            String token = freshGoogleToken(httpClient, linkStore, link);
            sendMessengerText(httpClient, pageToken, senderId,
                    classroomService.getNextDeadlineAfterNewestTurnedIn(token, ""));
        } else if (trimmed.equals("login") || trimmed.equals("connect") || trimmed.equals("link")) {
            String linkCode = randomId("lc");
            psidByLinkCode.put(linkCode, senderId);
            sendMessengerText(httpClient, pageToken, senderId,
                    "Log in with Facebook and Google here:\n" + publicBaseUrl + "/link?c=" + urlEncode(linkCode));
        } else {
            sendMessengerText(httpClient, pageToken, senderId,
                    "Hi! I'm RemindBot.\n"
                            + "• Send \"login\" to connect your accounts\n"
                            + "• Send \"due\" to see your next deadline");
        }
    }

    /** If the code belongs to a waiting website session, link that session to this Messenger user. */
    private static boolean tryLinkWithCode(HttpClient httpClient, LinkStore linkStore, String pageToken,
                                           String senderId, String rawCode) throws Exception {
        String code = rawCode.trim().toUpperCase(Locale.ROOT);
        String session = sessionByMessengerCode.get(code);
        if (session == null) return false;

        sessionByMessengerCode.remove(code);
        codeBySession.remove(session);
        bindSessionToPsid(session, senderId, linkStore);
        facebookDoneSessions.add(session);
        System.out.println("[Messenger Link] Session linked to PSID " + senderId);

        if (isFullyConnected(session, linkStore)) {
            if (messengerAnnouncedSessions.add(session)) {
                boolean ok = sendMessengerText(httpClient, pageToken, senderId, WELCOME_TEXT);
                if (!ok) messengerAnnouncedSessions.remove(session);
            }
        } else {
            sendMessengerText(httpClient, pageToken, senderId,
                    "✅ Messenger linked! Now go back to the website and log in with your school Google account.");
        }
        return true;
    }

    /** Adds the "Get Started" button to the Page's Messenger chat. */
    private static void setupGetStarted(HttpClient client, String pageToken) {
        try {
            String url = "https://graph.facebook.com/" + graphVersion
                    + "/me/messenger_profile?access_token=" + urlEncode(pageToken);
            HttpResponse<String> res = client.send(
                    HttpRequest.newBuilder().uri(URI.create(url))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    "{\"get_started\":{\"payload\":\"GET_STARTED\"}}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            System.out.println("[Setup] Get Started button: " + res.statusCode() + " " + res.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            System.err.println("[Setup] Could not set Get Started: " + e.getMessage());
        }
    }

    private static String stepAction(boolean done, String href, String todoLabel, String doneLabel) {
        return done
                ? "<span class='stamp'>DONE</span>"
                : "<a class='btn' href='" + href + "'>" + todoLabel + "</a>";
    }

    // ---------- Login state helpers ----------

    private static boolean claimOauthCode(String key) {
        long now = Instant.now().getEpochSecond();
        usedOauthCodes.values().removeIf(t -> t < now - 1800);
        return usedOauthCodes.putIfAbsent(key, now) == null;
    }

    /** A real Messenger PSID (not one of our temporary fb_ / student_ keys). */
    private static boolean isRealPsid(String key) {
        return key != null && !key.isBlank() && !key.startsWith("fb_") && !key.startsWith("student_");
    }

    /** True once this browser session has finished BOTH Facebook and Google login. */
    private static boolean isFullyConnected(String sessionId, LinkStore store) {
        if (!facebookDoneSessions.contains(sessionId)) return false;
        String key = accountKeyBySession.get(sessionId);
        if (key == null) return false;
        StudentLink link = store.get(key);
        return link != null && link.hasGoogle();
    }

    private static String nextPageAfterLogin(String sessionId, LinkStore store) {
        if (!isFullyConnected(sessionId, store)) return "/";
        return isRealPsid(accountKeyBySession.get(sessionId)) ? "/landing" : "/messenger-link";
    }

    /** One-time code for this session, shown on the website and used as the m.me ?ref= value. */
    private static String messengerCodeFor(String sessionId) {
        String existing = codeBySession.get(sessionId);
        if (existing != null) return existing;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            sb.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        }
        String code = sb.toString();
        sessionByMessengerCode.put(code, sessionId);
        codeBySession.put(sessionId, code);
        return code;
    }

    /** Ties this browser session to a real Messenger PSID, carrying over Google tokens from a temp key. */
    private static void bindSessionToPsid(String sessionId, String psid, LinkStore store) {
        String existing = accountKeyBySession.get(sessionId);
        StudentLink current = store.getOrCreate(psid);
        if (existing != null && !existing.isBlank() && !existing.equals(psid)) {
            StudentLink old = store.get(existing);
            if (old != null && old.hasGoogle() && !current.hasGoogle()) {
                String rt = old.getGoogleRefreshToken();
                store.saveGoogleTokens(psid, old.getGoogleAccessToken(),
                        (rt == null || rt.isBlank()) ? null : rt, old.getGoogleTokenExpiry());
                try {
                    store.saveReminderTime(psid, old.getReminderTime());
                } catch (RuntimeException ignored) {
                }
            }
        }
        accountKeyBySession.put(sessionId, psid);
    }

    /** If this session is fully connected AND has a real PSID, send the welcome message (once, with retry). */
    private static void maybeSendFirstMessageOnFullConnect(String sessionId, LinkStore store,
                                                           HttpClient httpClient, String messengerPageToken) {
        if (!isFullyConnected(sessionId, store)) {
            System.out.println("[Connect] Not fully connected yet, no welcome sent.");
            return;
        }
        if (messengerPageToken == null || messengerPageToken.isBlank()) {
            System.err.println("[Connect] MESSENGER_PAGE_ACCESS_TOKEN is empty, cannot send welcome.");
            return;
        }
        String psid = accountKeyBySession.get(sessionId);
        if (!isRealPsid(psid)) {
            System.out.println("[Connect] No real Messenger ID yet. Student must tap Get Started on the link page.");
            return;
        }
        if (!messengerAnnouncedSessions.add(sessionId)) return;

        try {
            boolean ok = sendMessengerText(httpClient, messengerPageToken, psid, WELCOME_TEXT);
            if (!ok) messengerAnnouncedSessions.remove(sessionId);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            messengerAnnouncedSessions.remove(sessionId);
        } catch (Exception e) {
            messengerAnnouncedSessions.remove(sessionId);
            System.err.println("[Connect] Failed to send first message: " + e.getMessage());
        }
    }

    private static String currentKey(HttpExchange exchange, LinkStore linkStore) {
        String sessionId = getOrCreateSession(exchange);
        if (!isFullyConnected(sessionId, linkStore)) return null;
        return accountKeyBySession.get(sessionId);
    }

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

    public static String freshGoogleToken(HttpClient client, LinkStore store, StudentLink link) {
        if (link == null) return "";
        String access = link.getGoogleAccessToken();
        long now = Instant.now().getEpochSecond();
        boolean stillValid = !access.isBlank() && link.getGoogleTokenExpiry() > now + 120;
        if (stillValid) return access;

        String refresh = link.getGoogleRefreshToken();
        if (refresh.isBlank()) return access;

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

    /** Kept because DashboardApi calls it. The bot's own messages no longer use it. */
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
        String key = (existing != null && !existing.isBlank()) ? existing : fallbackKey;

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
                "sid=" + urlEncode(newSid) + "; Path=/; HttpOnly; SameSite=Lax; Max-Age=2592000"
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

    private static String signState(String prefix, String sessionId) {
        long expiry = Instant.now().getEpochSecond() + 900;
        String payload = prefix + "|" + sessionId + "|" + expiry;
        String p = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return p + "." + hmac(p);
    }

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

    /** Sends a Messenger text. Returns true only if Facebook accepted it (HTTP 2xx). */
    private static boolean sendMessengerText(HttpClient client, String pageToken, String psid, String text)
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
        System.out.println("[Messenger " + res.statusCode() + "] to " + psid + ": " + res.body());
        logMessengerHint(res.statusCode(), res.body());
        return res.statusCode() >= 200 && res.statusCode() < 300;
    }

    private static void logMessengerHint(int status, String body) {
        if (status >= 200 && status < 300) return;
        String hint;
        if (body.contains("\"code\":190")) {
            hint = "Page access token is invalid or expired. Generate a new Page token and update MESSENGER_PAGE_ACCESS_TOKEN.";
        } else if (body.contains("2018001") || body.contains("No matching user")) {
            hint = "That ID is not a Messenger user id for this Page. The student must open the chat and tap Get Started first.";
        } else if (body.contains("2018278") || body.contains("outside of allowed window")) {
            hint = "More than 24 hours since the student last messaged the Page. Ask them to send any message (for example \"due\").";
        } else if (body.contains("\"code\":551")) {
            hint = "This person can't receive messages from the Page right now.";
        } else if (body.contains("\"code\":200") || body.contains("\"code\":10")) {
            hint = "Permission problem. In Development mode the person needs a role on the app (Admin/Developer/Tester), "
                    + "and the app needs pages_messaging.";
        } else {
            hint = "See the error above.";
        }
        System.err.println("[Messenger Hint] " + hint);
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

    /** The ?ref= value from an m.me link (arrives in referral / postback.referral). */
    private static String extractRef(String json) {
        Matcher m = Pattern.compile("\"ref\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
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
        if ("HEAD".equalsIgnoreCase(ex.getRequestMethod())) {
            ex.sendResponseHeaders(code, -1); // HEAD requests must not have a body
            ex.close();
            return;
        }
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}